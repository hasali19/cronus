package dev.hasali.cronus.download

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import org.fdroid.download.DownloadRequest
import org.fdroid.download.HttpDownloaderV2
import org.fdroid.download.HttpManager

/** Resumes a partial [destination] and verifies the hash of the file if the request has one. */
suspend fun HttpManager.download(
    request: DownloadRequest,
    destination: File,
    onProgress: (percent: Int) -> Unit = {},
) = runInterruptible(Dispatchers.IO) {
    val downloader = HttpDownloaderV2(this, request, destination)
    downloader.setListener { read, total ->
        if (total > 0) onProgress((read * 100 / total).toInt().coerceIn(0, 100))
    }
    downloader.download()
}
