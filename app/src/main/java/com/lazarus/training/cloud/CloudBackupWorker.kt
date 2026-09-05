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
            cloud.upload(inputData.getString("owner"), inputData.getString("generation"))
            Result.success()
        } catch (error: CancellationException) { throw error }
        catch (error: CloudFailure) { if (error.retryable) Result.retry() else Result.failure() }
        catch (_: SessionExpired) { Result.failure() }
        catch (_: Exception) { Result.failure() }
    }
}
