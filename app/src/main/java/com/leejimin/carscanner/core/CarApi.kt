package com.leejimin.carscanner.core

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/** 가계부 서버가 오류를 돌려줬을 때. status 로 다시 보낼지 판단한다. */
class CarApiFailure(val status: Int, message: String) : IOException(message)

/** 서버 주소 다듬기. 화면에서 받은 주소가 조금 달라도 같은 곳을 보게 한다. */
object ServerAddress {
    const val DEFAULT = "https://money.leejimin.kr"
    const val PATH = "/mobile/api.php"

    fun normalize(raw: String): String {
        var text = raw.trim()
        if (text.isEmpty()) return DEFAULT
        if (!text.startsWith("http://") && !text.startsWith("https://")) text = "https://$text"
        text = text.trimEnd('/')
        if (text.endsWith(PATH)) text = text.substring(0, text.length - PATH.length)
        return text
    }

    fun endpoint(raw: String): String = normalize(raw) + PATH
}

/**
 * 가계부 모바일 API 호출. money-app 과 같은 방식(X-Money-Token 헤더의 64자 토큰, POST JSON)을 쓴다.
 */
class CarApi(private val server: String, private val token: String) {

    fun post(action: String, input: Map<String, Any?> = emptyMap(), write: Boolean = false): Map<String, Any?> {
        val body = LinkedHashMap<String, Any?>(input)
        body["action"] = action
        if (write && body["requestId"] == null) body["requestId"] = UUID.randomUUID().toString()
        val connection = URL(ServerAddress.endpoint(server)).openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 12_000
            connection.readTimeout = 15_000
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.useCaches = false
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (token.isNotBlank()) connection.setRequestProperty("X-Money-Token", token)
            val bytes = Json.write(body).toByteArray(Charsets.UTF_8)
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
            val status = connection.responseCode
            val stream = if (status == 200) connection.inputStream else connection.errorStream
            val text = stream?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(4096)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (out.size() + read > 524_288) throw IOException("서버 응답이 너무 큽니다.")
                    out.write(buffer, 0, read)
                }
                out.toString("UTF-8")
            }.orEmpty()
            val parsed = runCatching { Json.parse(text) }.getOrNull()
            if (status != 200) {
                val message = (parsed as? Map<*, *>)?.get("error") as? String ?: "가계부 서버가 응답하지 않습니다."
                throw CarApiFailure(status, message.take(180))
            }
            return parsed as? Map<String, Any?> ?: throw IOException("서버 응답을 읽을 수 없습니다.")
        } finally {
            connection.disconnect()
        }
    }
}
