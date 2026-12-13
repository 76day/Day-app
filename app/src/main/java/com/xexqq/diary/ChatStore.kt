package com.xexqq.diary

import android.graphics.Bitmap
import android.util.Base64
import androidx.compose.runtime.Immutable
import com.xexqq.diary.core.Attachment
import com.xexqq.diary.core.Conversation
import com.xexqq.diary.core.conversationFromJson
import com.xexqq.diary.core.conversationToJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Короткая запись для списка диалогов: без загрузки всех сообщений в память интерфейса. */
@Immutable
data class ConvMeta(val id: String, val title: String, val updated: Long, val count: Int)

/**
 * История чатов: один JSON-файл на диалог в filesDir/chats, картинки вложений в filesDir/chat_att.
 * Запись через временный файл: если приложение убьют посреди сохранения, старая версия диалога останется целой.
 */
class ChatStore(private val root: File) {
    private val chats = File(root, "chats")
    private val att = File(root, "chat_att")

    init {
        chats.mkdirs()
        att.mkdirs()
    }

    private fun file(id: String) = File(chats, "$id.json")

    suspend fun list(): List<ConvMeta> = withContext(Dispatchers.IO) {
        (chats.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray())
            .mapNotNull { f -> runCatching { conversationFromJson(f.readText()) }.getOrNull() }
            .map { ConvMeta(it.id, it.title, it.updated, it.messages.size) }
            .sortedByDescending { it.updated }
    }

    suspend fun load(id: String): Conversation? = withContext(Dispatchers.IO) {
        runCatching { conversationFromJson(file(id).readText()) }.getOrNull()
    }

    suspend fun save(c: Conversation) = withContext(Dispatchers.IO) {
        val tmp = File(chats, "${c.id}.tmp")
        tmp.writeText(conversationToJson(c).toString())
        if (!tmp.renameTo(file(c.id))) {
            file(c.id).writeText(tmp.readText())
            tmp.delete()
        }
    }

    /** Удаляет диалог вместе с его картинками. */
    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        val c = runCatching { conversationFromJson(file(id).readText()) }.getOrNull()
        c?.messages?.flatMap { it.attachments }?.forEach { a -> a.image?.let { File(att, it).delete() } }
        file(id).delete()
        Unit
    }

    fun imageFile(name: String) = File(att, name)

    suspend fun saveImage(attId: String, bmp: Bitmap): String = withContext(Dispatchers.IO) {
        val name = "$attId.jpg"
        File(att, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        name
    }

    suspend fun deleteImage(a: Attachment) = withContext(Dispatchers.IO) {
        a.image?.let { File(att, it).delete() }
        Unit
    }

    /** data URL картинки для vision-запроса. Слишком большие файлы (больше 4 МБ) не отправляем. */
    fun imageDataUrl(a: Attachment): String? {
        val f = a.image?.let { File(att, it) } ?: return null
        if (!f.isFile || f.length() > 4L * 1024 * 1024) return null
        return "data:image/jpeg;base64," + Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)
    }
}
