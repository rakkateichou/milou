package com.santiifm.milou.data.service

import com.santiifm.milou.util.Constants
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DownloadHttpClient @Inject constructor() {
    // Milou r: [from] > 0 continues a download from that byte (RangeDownload): 206, 200 or 416 are answers too.
    fun createConnection(downloadUrl: String, from: Long = 0L): HttpURLConnection {
        val url = URL(downloadUrl)
        val connection = url.openConnection() as HttpURLConnection
        
        connection.requestMethod = "GET"
        connection.setRequestProperty("User-Agent", "Wget/1.25.0")
        connection.setRequestProperty("Accept-Encoding", "identity")
        connection.setRequestProperty("Connection", "Keep-Alive")
        connection.connectTimeout = Constants.CONNECTION_TIMEOUT_MS.toInt()
        connection.readTimeout = Constants.READ_TIMEOUT_MS.toInt()
        if (from > 0) connection.setRequestProperty("Range", "bytes=$from-")
        
        val redirectResponseCode = connection.responseCode
        if (redirectResponseCode != HttpURLConnection.HTTP_OK && !(from > 0 && RangeDownload.isRangeAnswer(redirectResponseCode))) {
            throw Exception("HTTP Error after redirect: $redirectResponseCode")
        }
        
        return connection
    }
}
