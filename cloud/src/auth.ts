import { createRemoteJWKSet, errors, jwtVerify, type JWTVerifyGetKey } from 'jose';
import { ApiError } from './errors';

export interface Env {
  WORKOS_CLIENT_ID: string;
  WORKOS_ISSUER: string;
  WORKOS_ALLOWED_USER_IDS: string;
  WORKOS_AUDIENCE?: string;
  TURSO_DATABASE_URL: string;
  TURSO_AUTH_TOKEN: string;
}

const keySets = new Map<string, JWTVerifyGetKey>();

export async function authenticate(request: Request, env: Env, testKeys?: JWTVerifyGetKey): Promise<string> {
  if (!/^client_[A-Za-z0-9]+$/.test(env.WORKOS_CLIENT_ID) || !env.WORKOS_ALLOWED_USER_IDS || !env.WORKOS_ISSUER?.startsWith('https://')) {
    throw new ApiError(503, 'not_configured', 'Cloud authentication is not configured.');
  }
  const match = /^Bearer ([^\s]+)$/.exec(request.headers.get('Authorization') ?? '');
  if (!match || match[1].length > 16_384) throw new ApiError(401, 'unauthorized', 'Sign in to access cloud backups.');
  let keys = testKeys;
  if (!keys) {
    keys = keySets.get(env.WORKOS_CLIENT_ID);
    if (!keys) {
      keys = createRemoteJWKSet(new URL(`https://api.workos.com/sso/jwks/${env.WORKOS_CLIENT_ID}`), { timeoutDuration: 5000 });
      keySets.set(env.WORKOS_CLIENT_ID, keys);
    }
  }
  let subject: string;
  try {
    // WorkOS access tokens normally omit aud. A client-specific JWKS pins the
    // environment; if aud is present it must also match the configured audience.
    const issuer = env.WORKOS_ISSUER.replace(/\/$/, '');
    const issuers = [issuer, `${issuer}/`];
    // The existing Lazarus WorkOS setup also issues client-scoped native tokens.
    if (issuer === 'https://api.workos.com') issuers.push(`${issuer}/user_management/${env.WORKOS_CLIENT_ID}`);
    const { payload } = await jwtVerify(match[1], keys, {
      algorithms: ['RS256'], issuer: issuers,
      requiredClaims: ['sub', 'sid', 'exp', 'iat'], clockTolerance: 5,
      ...(env.WORKOS_AUDIENCE ? { audience: env.WORKOS_AUDIENCE } : {}),
    });
    if (!payload.sub || !/^user_[A-Za-z0-9]+$/.test(payload.sub) || typeof payload.sid !== 'string' || !payload.sid) throw new Error('claims');
    if (typeof payload.iat !== 'number' || payload.iat > Date.now() / 1000 + 5) throw new Error('issued in future');
    if (payload.aud && ![payload.aud].flat().includes(env.WORKOS_AUDIENCE || env.WORKOS_CLIENT_ID)) throw new Error('audience');
    subject = payload.sub;
  } catch (error) {
    if (error instanceof errors.JWKSTimeout || error instanceof TypeError || (error instanceof errors.JOSEError && error.code === 'ERR_JOSE_GENERIC')) {
      throw new ApiError(503, 'auth_unavailable', 'Cloud authentication is temporarily unavailable. Please retry.');
    }
    throw new ApiError(401, 'unauthorized', 'Cloud authentication was rejected. Sign in again or check the server configuration.');
  }
  if (!env.WORKOS_ALLOWED_USER_IDS.split(',').map(s => s.trim()).includes(subject)) {
    throw new ApiError(403, 'account_not_allowed', 'This account is not enabled for Lazarus cloud backup.');
  }
  return `${env.WORKOS_CLIENT_ID}:${subject}`;
}
