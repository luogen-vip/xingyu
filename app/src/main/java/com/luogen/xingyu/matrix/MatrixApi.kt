package com.luogen.xingyu.matrix

import com.luogen.xingyu.core.BackendException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

class MatrixApi(val baseUrl: String) {
    val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }
    var accessToken: String = ""
    var userId: String = ""
    var deviceId: String = ""

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(65, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    fun url(path: String): String {
        val base = baseUrl.trimEnd('/')
        return if (path.startsWith("http")) path else base + path
    }

    private fun authHeader(): String = "Bearer $accessToken"

    suspend fun request(
        method: String,
        path: String,
        body: JsonObject? = null,
        auth: Boolean = true,
        readTimeoutSec: Long = 65
    ): JsonObject = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(url(path))
        if (auth && accessToken.isNotEmpty()) builder.header("Authorization", authHeader())
        val reqBody: RequestBody? = body?.toString()?.toRequestBody(jsonMedia)
        when (method) {
            "GET" -> builder.get()
            "POST" -> builder.post(reqBody ?: ByteArray(0).toRequestBody(jsonMedia))
            "PUT" -> builder.put(reqBody ?: ByteArray(0).toRequestBody(jsonMedia))
            "DELETE" -> builder.delete()
            else -> builder.get()
        }
        val call = client.newBuilder()
            .readTimeout(readTimeoutSec, TimeUnit.SECONDS)
            .build()
            .newCall(builder.build())
        try {
            call.execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                val obj = runCatching {
                    if (text.isBlank()) buildJsonObject { } else json.parseToJsonElement(text).jsonObject
                }.getOrElse { buildJsonObject { } }
                if (!resp.isSuccessful) {
                    val errcode = obj["errcode"]?.jsonPrimitive?.contentOrNull ?: ""
                    val err = obj["error"]?.jsonPrimitive?.contentOrNull ?: "HTTP ${resp.code}"
                    throw BackendException(describeError(resp.code, errcode, err), resp.code)
                }
                obj
            }
        } catch (e: BackendException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw BackendException("连接超时，该服务器在当前网络下可能无法访问")
        } catch (e: ConnectException) {
            throw BackendException("无法连接服务器，请检查网络或更换服务器")
        } catch (e: UnknownHostException) {
            throw BackendException("服务器地址不存在或域名解析失败")
        } catch (e: Exception) {
            throw BackendException("网络异常：${e.message ?: "未知错误"}")
        }
    }

    private fun describeError(code: Int, errcode: String, err: String): String = when {
        errcode == "M_FORBIDDEN" && (err.contains("Invalid password", true) || err.contains("password", true)) ->
            "用户名或密码错误"
        errcode == "M_USER_IN_USE" -> "该用户名已被注册"
        errcode == "M_INVALID_USERNAME" -> "用户名不合法，仅支持小写字母、数字及 _ . - = +"
        errcode == "M_UNKNOWN_TOKEN" -> "登录状态已失效，请重新登录"
        errcode == "M_LIMIT_EXCEEDED" -> "操作过于频繁，请稍后再试"
        errcode == "M_ROOM_IN_USE" -> "该群组地址已被占用"
        errcode == "M_NOT_FOUND" -> "服务器上不存在该地址"
        errcode == "M_UNRECOGNIZED" || code == 404 -> "服务器不支持该操作（$err）"
        code == 401 -> "认证失败：$err"
        code == 403 -> "没有权限：$err"
        else -> err
    }

    suspend fun versions(): JsonObject = request("GET", "/_matrix/client/versions", auth = false, readTimeoutSec = 20)

    suspend fun login(username: String, password: String, deviceName: String): JsonObject {
        val body = buildJsonObject {
            put("type", "m.login.password")
            put("identifier", buildJsonObject {
                put("type", "m.id.user")
                put("user", username)
            })
            put("password", password)
            put("initial_device_display_name", deviceName)
        }
        val res = request("POST", "/_matrix/client/v3/login", body, auth = false)
        accessToken = res["access_token"]?.jsonPrimitive?.contentOrNull ?: ""
        userId = res["user_id"]?.jsonPrimitive?.contentOrNull ?: ""
        deviceId = res["device_id"]?.jsonPrimitive?.contentOrNull ?: ""
        if (accessToken.isEmpty()) throw BackendException("登录失败：服务器未返回访问令牌")
        return res
    }

    suspend fun register(username: String, password: String, deviceName: String, token: String = ""): JsonObject {
        fun payload(auth: JsonObject?): JsonObject = buildJsonObject {
            put("username", username)
            put("password", password)
            put("initial_device_display_name", deviceName)
            put("inhibit_login", false)
            if (auth != null) put("auth", auth)
        }

        var res = try {
            request("POST", "/_matrix/client/v3/register", payload(null), auth = false)
        } catch (e: BackendException) {
            if (e.code != 401) throw e
            null
        }
        if (res != null) {
            accessToken = res["access_token"]?.jsonPrimitive?.contentOrNull ?: ""
            userId = res["user_id"]?.jsonPrimitive?.contentOrNull ?: ""
            deviceId = res["device_id"]?.jsonPrimitive?.contentOrNull ?: ""
            return res
        }
        // UIA flow: probe session
        val probe = try {
            request("POST", "/_matrix/client/v3/register", payload(null), auth = false)
        } catch (e: BackendException) {
            if (e.code != 401) throw e
            buildJsonObject { }
        }
        val session = probe["session"]?.jsonPrimitive?.contentOrNull ?: ""
        val flows = probe["flows"]?.jsonArray ?: JsonArray(emptyList())
        val types = flows.flatMap { flow ->
            runCatching { flow.jsonObject["stages"]!!.jsonArray.map { it.jsonPrimitive.content } }.getOrDefault(emptyList())
        }.toSet()
        val auth = when {
            token.isNotEmpty() && types.contains("m.login.registration_token") -> buildJsonObject {
                put("type", "m.login.registration_token")
                put("token", token)
                put("session", session)
            }
            types.contains("m.login.dummy") -> buildJsonObject {
                put("type", "m.login.dummy")
                put("session", session)
            }
            else -> throw BackendException("该服务器要求网页注册（验证码/条款），请使用网页注册入口")
        }
        res = request("POST", "/_matrix/client/v3/register", payload(auth), auth = false)
        accessToken = res["access_token"]?.jsonPrimitive?.contentOrNull ?: ""
        userId = res["user_id"]?.jsonPrimitive?.contentOrNull ?: ""
        deviceId = res["device_id"]?.jsonPrimitive?.contentOrNull ?: ""
        if (accessToken.isEmpty()) throw BackendException("注册成功但未获取到登录令牌，请直接登录")
        return res
    }

    suspend fun whoami(): JsonObject = request("GET", "/_matrix/client/v3/account/whoami")

    suspend fun sync(since: String?, timeoutMs: Long = 30000): JsonObject {
        val sb = StringBuilder("/_matrix/client/v3/sync?timeout=$timeoutMs&filter=")
        val filter = buildJsonObject {
            put("room", buildJsonObject {
                put("timeline", buildJsonObject { put("limit", 40) })
                put("state", buildJsonObject { put("lazy_load_members", true) })
                put("ephemeral", buildJsonObject { put("limit", 40) })
            })
            put("presence", buildJsonObject { put("limit", 100) })
        }
        sb.append(java.net.URLEncoder.encode(filter.toString(), "UTF-8"))
        if (!since.isNullOrEmpty()) sb.append("&since=").append(java.net.URLEncoder.encode(since, "UTF-8"))
        return request("GET", sb.toString(), null, readTimeoutSec = 70)
    }

    suspend fun sendEvent(roomId: String, type: String, content: JsonObject, txnId: String): String {
        val path = "/_matrix/client/v3/rooms/${enc(roomId)}/send/${enc(type)}/${enc(txnId)}"
        val res = request("PUT", path, content)
        return res["event_id"]?.jsonPrimitive?.contentOrNull ?: ""
    }

    suspend fun redact(roomId: String, eventId: String, reason: String, txnId: String) {
        request("PUT", "/_matrix/client/v3/rooms/${enc(roomId)}/redact/${enc(eventId)}/${enc(txnId)}",
            buildJsonObject { put("reason", reason) })
    }

    suspend fun typing(roomId: String, typing: Boolean, timeout: Int = 8000) {
        request("PUT", "/_matrix/client/v3/rooms/${enc(roomId)}/typing/${enc(userId)}",
            buildJsonObject { put("typing", typing); put("timeout", timeout) })
    }

    suspend fun readReceipt(roomId: String, eventId: String) {
        request("POST", "/_matrix/client/v3/rooms/${enc(roomId)}/receipt/m.read/${enc(eventId)}",
            buildJsonObject { })
    }

    suspend fun join(roomIdOrAlias: String): String {
        val res = request("POST", "/_matrix/client/v3/join/${enc(roomIdOrAlias)}", buildJsonObject { })
        return res["room_id"]?.jsonPrimitive?.contentOrNull ?: roomIdOrAlias
    }

    suspend fun leave(roomId: String) {
        request("POST", "/_matrix/client/v3/rooms/${enc(roomId)}/leave", buildJsonObject { })
    }

    suspend fun invite(roomId: String, userId: String) {
        request("POST", "/_matrix/client/v3/rooms/${enc(roomId)}/invite",
            buildJsonObject { put("user_id", userId) })
    }

    suspend fun kick(roomId: String, userId: String, reason: String = "") {
        request("POST", "/_matrix/client/v3/rooms/${enc(roomId)}/kick",
            buildJsonObject { put("user_id", userId); put("reason", reason) })
    }

    suspend fun ban(roomId: String, userId: String, banned: Boolean) {
        val path = if (banned) "ban" else "unban"
        request("POST", "/_matrix/client/v3/rooms/${enc(roomId)}/$path",
            buildJsonObject { put("user_id", userId) })
    }

    suspend fun createRoom(name: String, topic: String, invitees: List<String>, isPublic: Boolean, alias: String = ""): String {
        val body = buildJsonObject {
            put("name", name)
            if (topic.isNotEmpty()) put("topic", topic)
            put("preset", if (isPublic) "public_chat" else "private_chat")
            if (isPublic) put("visibility", "public")
            put("invite", JsonArray(invitees.map { JsonPrimitive(it) }))
            if (alias.isNotEmpty()) {
                put("room_alias_name", alias)
            }
        }
        val res = request("POST", "/_matrix/client/v3/createRoom", body)
        return res["room_id"]?.jsonPrimitive?.contentOrNull ?: throw BackendException("创建会话失败")
    }

    suspend fun sendState(roomId: String, type: String, content: JsonObject, stateKey: String = "") {
        val path = "/_matrix/client/v3/rooms/${enc(roomId)}/state/${enc(type)}" +
            if (stateKey.isNotEmpty()) "/${enc(stateKey)}" else ""
        request("PUT", path, content)
    }

    suspend fun roomMembers(roomId: String): JsonArray {
        val res = request("GET", "/_matrix/client/v3/rooms/${enc(roomId)}/members")
        return res["chunk"]?.jsonArray ?: JsonArray(emptyList())
    }

    suspend fun upload(bytes: ByteArray, mime: String, name: String): String {
        val path = "/_matrix/media/v3/upload?filename=" + java.net.URLEncoder.encode(name, "UTF-8")
        val req = Request.Builder()
            .url(url(path))
            .header("Authorization", authHeader())
            .post(bytes.toRequestBody(mime.toMediaType()))
            .build()
        return withContext(Dispatchers.IO) {
            try {
                client.newCall(req).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) throw BackendException("上传失败：HTTP ${resp.code}")
                    val obj = json.parseToJsonElement(text).jsonObject
                    obj["content_uri"]?.jsonPrimitive?.contentOrNull ?: throw BackendException("上传失败：无返回地址")
                }
            } catch (e: BackendException) {
                throw e
            } catch (e: Exception) {
                throw BackendException("上传失败：${e.message}")
            }
        }
    }

    fun mediaDownloadUrl(mxc: String): String {
        if (!mxc.startsWith("mxc://")) return mxc
        val rest = mxc.removePrefix("mxc://")
        val server = rest.substringBefore('/')
        val id = rest.substringAfter('/', "")
        return "${baseUrl.trimEnd('/')}/_matrix/media/v3/download/$server/$id?allow_redirect=true"
    }

    fun thumbUrl(mxc: String, size: Int = 512): String {
        if (!mxc.startsWith("mxc://")) return mxc
        val rest = mxc.removePrefix("mxc://")
        val server = rest.substringBefore('/')
        val id = rest.substringAfter('/', "")
        return "${baseUrl.trimEnd('/')}/_matrix/media/v3/thumbnail/$server/$id?width=$size&height=$size&method=crop"
    }

    suspend fun searchUsers(term: String): JsonArray {
        val res = request("POST", "/_matrix/client/v3/user_directory/search",
            buildJsonObject { put("search_term", term); put("limit", 30) })
        return res["results"]?.jsonArray ?: JsonArray(emptyList())
    }

    suspend fun profile(userId: String): JsonObject =
        request("GET", "/_matrix/client/v3/profile/${enc(userId)}", null, auth = accessToken.isNotEmpty())

    suspend fun setDisplayName(name: String) {
        request("PUT", "/_matrix/client/v3/profile/${enc(userId)}/displayname", buildJsonObject { put("displayname", name) })
    }

    suspend fun setAvatarUrl(url: String) {
        request("PUT", "/_matrix/client/v3/profile/${enc(userId)}/avatar_url", buildJsonObject { put("avatar_url", url) })
    }

    suspend fun setPresence(state: String, status: String) {
        request("PUT", "/_matrix/client/v3/presence/${enc(userId)}/status",
            buildJsonObject { put("presence", state); if (status.isNotEmpty()) put("status_msg", status) })
    }

    suspend fun putAccountData(type: String, content: JsonObject) {
        request("PUT", "/_matrix/client/v3/user/${enc(userId)}/account_data/${enc(type)}", content)
    }

    suspend fun getAccountData(type: String): JsonObject =
        request("GET", "/_matrix/client/v3/user/${enc(userId)}/account_data/${enc(type)}")

    suspend fun resolveAlias(alias: String): String {
        val res = request("GET", "/_matrix/client/v3/directory/room/${enc(alias)}", null, auth = false)
        return res["room_id"]?.jsonPrimitive?.contentOrNull ?: ""
    }

    suspend fun logout() {
        runCatching { request("POST", "/_matrix/client/v3/logout", buildJsonObject { }) }
    }

    suspend fun deactivate(): JsonObject =
        request("POST", "/_matrix/client/v3/account/deactivate", buildJsonObject {
            put("auth", buildJsonObject { put("type", "m.login.password") })
        })

    companion object {
        fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    }
}

fun JsonObject.str(key: String): String = this[key]?.jsonPrimitive?.contentOrNull ?: ""
fun JsonObject.long(key: String): Long = this[key]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
fun JsonObject.intVal(key: String): Int = this[key]?.jsonPrimitive?.intOrNull ?: 0
fun JsonObject.bool(key: String): Boolean = this[key]?.jsonPrimitive?.booleanOrNull ?: false
fun JsonObject.obj(key: String): JsonObject? = runCatching { this[key]!!.jsonObject }.getOrNull()
fun JsonObject.arr(key: String): JsonArray = runCatching { this[key]!!.jsonArray }.getOrDefault(JsonArray(emptyList()))
fun JsonElement.safeStr(): String = runCatching { jsonPrimitive.contentOrNull ?: "" }.getOrDefault("")