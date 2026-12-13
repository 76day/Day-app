package com.xexqq.diary

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.xexqq.diary.core.BackupException
import com.xexqq.diary.core.ImportPreview
import com.xexqq.diary.core.MAX_BACKUP_CHARS
import com.xexqq.diary.core.ParsedBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Файл, ожидающий подтверждения пользователя. */
class PendingImport(val parsed: ParsedBackup, val preview: ImportPreview)

suspend fun readBackupText(ctx: Context, uri: Uri): String = withContext(Dispatchers.IO) {
    val stream = ctx.contentResolver.openInputStream(uri) ?: throw BackupException("Не удалось открыть файл")
    stream.bufferedReader(Charsets.UTF_8).use { r ->
        val sb = StringBuilder()
        val buf = CharArray(16 * 1024)
        while (true) {
            val n = r.read(buf)
            if (n < 0) break
            sb.append(buf, 0, n)
            if (sb.length > MAX_BACKUP_CHARS) throw BackupException("Файл слишком большой")
        }
        sb.toString()
    }
}

suspend fun writeBackupText(ctx: Context, uri: Uri, text: String) = withContext(Dispatchers.IO) {
    val out = ctx.contentResolver.openOutputStream(uri, "wt") ?: throw BackupException("Не удалось создать файл")
    out.bufferedWriter(Charsets.UTF_8).use { it.write(text) }
}

@Composable
fun ImportDialog(p: PendingImport, onReplace: () -> Unit, onMerge: () -> Unit, onDismiss: () -> Unit) {
    val t = LocalT.current
    val pv = p.preview
    val shape = RoundedCornerShape(28.dp)
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().clip(shape).background(t.bg).panel(shape).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Tx("Импорт расписания", t.ink, 20.sp, FontWeight.Bold)
            if (pv.migrated) {
                Tx("Файл старого формата (v${pv.schemaVersion}): из него будут взяты только расписание и время уроков.", t.muted, 13.sp)
            }
            Tx("Уроков в файле: ${pv.lessons}, из них новых для вас: ${pv.newLessons}", t.ink, 15.sp)
            Tx(if (pv.hasTiming) "Время уроков: есть в файле" else "Времени уроков в файле нет", t.ink, 15.sp)
            Tx("Заменить: расписание (и время уроков, если оно есть в файле) станет таким, как в файле.", t.muted, 13.sp, m = Modifier.padding(top = 6.dp))
            Tx("Слить: добавятся только недостающие уроки, время останется вашим.", t.muted, 13.sp)
            Tx("Ваши правки, задания, заметки и настройки не меняются ни в одном из вариантов.", t.muted, 13.sp)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DlgBtn("Отмена", t.ink, t.accent.copy(alpha = .12f), onDismiss)
                Spacer(Modifier.weight(1f))
                DlgBtn("Слить", t.ink, t.accent.copy(alpha = .12f), onMerge)
                DlgBtn("Заменить", t.onAccent, t.accent, onReplace)
            }
        }
    }
}

@Composable
fun InfoDialog(title: String, text: String, onDismiss: () -> Unit) {
    val t = LocalT.current
    val shape = RoundedCornerShape(28.dp)
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().clip(shape).background(t.bg).panel(shape).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Tx(title, t.ink, 20.sp, FontWeight.Bold)
            Tx(text, t.muted, 14.sp)
            Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.weight(1f))
                DlgBtn("Понятно", t.onAccent, t.accent, onDismiss)
            }
        }
    }
}
