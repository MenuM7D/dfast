package dfast.app.util.extractors

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

object NetworkUtil {

    fun genericRequest(url: String): JSONObject {
        Log.e(NetworkUtil.toString(), url)
        val reader: BufferedReader
        var line: String?
        val responseContent = StringBuilder()
        val conn: HttpURLConnection
        var json = JSONObject()
        val net = dfast.app.util.NetTiming.start("feed")
        try {
            val req = URL(url)
            conn = req.openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 3000
            conn.readTimeout = 5000
            if (conn.responseCode < 300) {
                net.connected()
                reader = BufferedReader(InputStreamReader(conn.inputStream))
                while (reader.readLine().also { line = it } != null) {
                    net.firstByte()
                    responseContent.append(line)
                }
                reader.close()
                json = JSONObject(responseContent.toString())
                if (json.has("error")) {
                    throw Exception()
                }
            }
            conn.disconnect()
            dfast.app.util.NetTiming.done(net, responseContent.length.toLong())
        } catch (e: Exception) {
            dfast.app.util.NetTiming.done(net, responseContent.length.toLong(), true)
            Log.e(NetworkUtil.toString(), e.toString())
        }
        return json
    }

    fun genericArrayRequest(url: String): JSONArray {
        Log.e(NetworkUtil.toString(), url)
        val reader: BufferedReader
        var line: String?
        val responseContent = StringBuilder()
        val conn: HttpURLConnection
        var json = JSONArray()
        val net = dfast.app.util.NetTiming.start("feed-array")
        try {
            val req = URL(url)
            conn = req.openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 3000
            conn.readTimeout = 5000
            if (conn.responseCode < 300) {
                net.connected()
                reader = BufferedReader(InputStreamReader(conn.inputStream))
                while (reader.readLine().also { line = it } != null) {
                    net.firstByte()
                    responseContent.append(line)
                }
                reader.close()
                json = JSONArray(responseContent.toString())
            }
            conn.disconnect()
            dfast.app.util.NetTiming.done(net, responseContent.length.toLong())
        } catch (e: Exception) {
            dfast.app.util.NetTiming.done(net, responseContent.length.toLong(), true)
            Log.e(NetworkUtil.toString(), e.toString())
        }
        return json
    }
}