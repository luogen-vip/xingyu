package com.luogen.xingyu.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.decodeFromJsonElement
import java.io.File
import java.security.MessageDigest

@Serializable
data class AppSettings(
    val theme: String = "system",
    val language: String = "system",
    val hideNotificationContent: Boolean = false,
    val notificationSound: Boolean = true,
    val vibration: Boolean = true,
    val callRingtone: String = "",
    val msgSound: String = "",
    val bubble: Int = 0,
    val background: String = "",
    val relayAccounts: Boolean = false,
    val showOnlineStatus: Boolean = true,
    val autoDownload: Boolean = true,
    val readReceipts: Boolean = true,
    val typingIndicator: Boolean = true,
    val lastAccountId: String = "",
    val acceptedTerms: Boolean = false,
    val dynamicColor: Boolean = false,
    val momentsNotify: Boolean = true,
    val foregroundService: Boolean = true
)

object Store {
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
        isLenient = true
        coerceInputValues = true
    }

    @Volatile private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private fun root(): File {
        val ctx = appContext ?: error("Store not initialized")
        val dir = File(ctx.filesDir, "xingyu")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun mediaDir(): File {
        val dir = File(root(), "media")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun accountDir(accountId: String): File {
        val dir = File(root(), "accounts/" + hash(accountId))
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun hash(value: String): String {
        val bytes = MessageDigest.getInstance("SHA-1").digest(value.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }

    @Synchronized
    fun loadSettings(): AppSettings {
        val f = File(root(), "settings.json")
        return runCatching {
            if (f.exists()) json.decodeFromString<AppSettings>(f.readText()) else AppSettings()
        }.getOrDefault(AppSettings())
    }

    @Synchronized
    fun saveSettings(settings: AppSettings) {
        write(File(root(), "settings.json"), json.encodeToString(settings))
    }

    @Synchronized
    fun loadAccounts(): List<Account> {
        val f = File(root(), "accounts.json")
        return runCatching {
            if (f.exists()) json.decodeFromString<List<Account>>(f.readText()) else emptyList()
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun saveAccounts(accounts: List<Account>) {
        write(File(root(), "accounts.json"), json.encodeToString(accounts))
    }

    @Synchronized
    fun loadConversations(accountId: String): List<Conversation> {
        val f = File(accountDir(accountId), "conversations.json")
        return runCatching {
            if (f.exists()) json.decodeFromString<List<Conversation>>(f.readText()) else emptyList()
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun saveConversations(accountId: String, list: List<Conversation>) {
        write(File(accountDir(accountId), "conversations.json"), json.encodeToString(list))
    }

    @Synchronized
    fun loadContacts(accountId: String): List<Contact> {
        val f = File(accountDir(accountId), "contacts.json")
        return runCatching {
            if (f.exists()) json.decodeFromString<List<Contact>>(f.readText()) else emptyList()
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun saveContacts(accountId: String, list: List<Contact>) {
        write(File(accountDir(accountId), "contacts.json"), json.encodeToString(list))
    }

    @Synchronized
    fun loadMoments(accountId: String): List<Moment> {
        val f = File(accountDir(accountId), "moments.json")
        return runCatching {
            if (f.exists()) json.decodeFromString<List<Moment>>(f.readText()) else emptyList()
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun saveMoments(accountId: String, list: List<Moment>) {
        write(File(accountDir(accountId), "moments.json"), json.encodeToString(list))
    }

    private fun messageFile(accountId: String, convId: String): File {
        val dir = File(accountDir(accountId), "messages")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, hash(convId) + ".json")
    }

    @Synchronized
    fun loadMessages(accountId: String, convId: String): List<Message> {
        val f = messageFile(accountId, convId)
        if (!f.exists()) return emptyList()
        val raw = runCatching { f.readText() }.getOrNull() ?: return emptyList()
        runCatching { json.decodeFromString<List<Message>>(raw) }.getOrNull()?.let { return it }
        // 整份解析失败时逐条抢救，避免一个坏字段导致整段聊天记录“消失”
        return runCatching {
            val arr = json.parseToJsonElement(raw).jsonArray
            val good = arr.mapNotNull { el ->
                runCatching { json.decodeFromJsonElement<Message>(el) }.getOrNull()
            }
            if (good.isNotEmpty()) saveMessages(accountId, convId, good)
            good
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun saveMessages(accountId: String, convId: String, list: List<Message>) {
        val trimmed = if (list.size > 600) list.takeLast(600) else list
        write(messageFile(accountId, convId), json.encodeToString(trimmed))
    }

    fun deleteMessages(accountId: String, convId: String) {
        runCatching { messageFile(accountId, convId).delete() }
    }

    fun deleteAccountData(accountId: String) {
        runCatching { accountDir(accountId).deleteRecursively() }
    }

    private fun write(file: File, content: String) {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(content)
            if (file.exists()) file.delete()
            tmp.renameTo(file)
        }
    }

    fun formatCache(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format("%.1f KB", bytes / 1024.0)
        bytes < 1024L * 1024 * 1024 -> String.format("%.1f MB", bytes / 1024.0 / 1024.0)
        else -> String.format("%.2f GB", bytes / 1024.0 / 1024.0 / 1024.0)
    }

    fun cacheSize(): Long {
        var total = 0L
        runCatching {
            root().walkTopDown().filter { it.isFile }.forEach { total += it.length() }
        }
        return total
    }

    fun clearCache() {
        runCatching {
            File(root(), "media").deleteRecursively()
            mediaDir()
            root().walkTopDown().filter { it.isFile && it.name.endsWith(".tmp") }.forEach { it.delete() }
        }
    }
}