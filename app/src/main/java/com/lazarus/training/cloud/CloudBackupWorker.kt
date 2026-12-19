package com.lazarus.training.cloud

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.lazarus.training.LazarusApplication
import kotlinx.coroutines.CancellationException

class CloudBackupWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val cloud = (applicationContext as LazarusApplication).cloud
        return try {
            if (inputData.getBoolean("pullOnly", false)) {
                if (cloud.pullAgentSets() > 0) cloud.scheduleBackup()
                return Result.success()
            }
            // Import agent sets first so this backup includes them. A failed pull never blocks the backup.
            try { cloud.pullAgentSets() } catch (error: CancellationException) { throw error } catch (_: Exception) {}
            cloud.upload(inputData.getString("owner"), inputData.getString("generation"))
            Result.success()
        } catch (error: CancellationException) { throw error }
        catch (error: CloudFailure) { if (error.retryable) Result.retry() else Result.failure() }
        catch (_: SessionExpired) { Result.failure() }
        catch (_: Exception) { Result.failure() }
    }
}
