package app.moneytracker.data.io

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.withTransaction
import app.moneytracker.data.db.AppDatabase
import app.moneytracker.domain.repository.BackupFormatException
import app.moneytracker.domain.repository.BackupFormatException.Reason
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Копия файла базы целиком и восстановление из неё (с проверкой, что Room откроет этот файл). */
class DatabaseFileBackup(
    private val context: Context,
    private val db: AppDatabase,
) {

    suspend fun backupDatabase(out: OutputStream) = withContext(Dispatchers.IO) {
        val source = context.getDatabasePath(AppDatabase.NAME)
        val dir = File(context.cacheDir, "backup").apply { deleteRecursively(); mkdirs() }
        val copy = File(dir, AppDatabase.NAME)
        try {
            // WAL: свежие изменения лежат в -wal, и checkpoint не всегда может их перенести — открытый
            // читатель держит старый снимок. Поэтому копируем .db вместе с -wal, держа пишущую транзакцию:
            // пока она открыта, никто не закоммитит и не сбросит -wal, и пара файлов согласована.
            db.withTransaction {
                source.copyTo(copy)
                File(source.path + "-wal").takeIf { it.exists() }?.copyTo(File(copy.path + "-wal"))
            }
            // Копия сама применяет свой -wal; journal_mode=DELETE вливает его в .db и удаляет — получаем один файл.
            SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READWRITE).use { c ->
                c.rawQuery("PRAGMA journal_mode=DELETE", null).use { it.moveToFirst() }
            }
            copy.inputStream().use { it.copyTo(out) }
            out.flush()
        } finally {
            dir.deleteRecursively()
        }
    }

    suspend fun restoreDatabase(input: InputStream) = withContext(Dispatchers.IO) {
        val target = context.getDatabasePath(AppDatabase.NAME)
        // Готовим файл рядом с базой: нехватка места или ошибка записи всплывут, пока живая база ещё открыта,
        // а в том же каталоге подмена — атомарное переименование, без окна с наполовину записанным файлом.
        val staged = File(target.path + ".restore")
        try {
            staged.outputStream().use { input.copyTo(it) }
            validateBackup(staged)
            db.close()
            // После close SQLite уже перенёс -wal в .db; старые -wal/-shm не должны примениться к новому файлу.
            File(target.path + "-wal").delete()
            File(target.path + "-shm").delete()
            Files.move(staged.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            staged.delete()
            File(staged.path + "-wal").delete()
            File(staged.path + "-shm").delete()
            File(staged.path + "-journal").delete()
        }
        Unit
    }

    /** Проверки до подмены: это SQLite, это наша схема, версия не новее, файл не повреждён. */
    internal fun validateBackup(file: File) {
        val header = file.inputStream().use { s -> ByteArray(16).also { s.read(it) } }
        if (!header.contentEquals(SQLITE_HEADER)) throw BackupFormatException(Reason.NOT_A_BACKUP)

        val current = db.openHelper.readableDatabase
        val currentVersion = current.version
        val currentHash = current.query("SELECT identity_hash FROM room_master_table").use { c -> if (c.moveToFirst()) c.getString(0) else null }

        try {
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { backup ->
                if (backup.version > currentVersion) throw BackupFormatException(Reason.NEWER_VERSION)
                val hash = backup.rawQuery("SELECT identity_hash FROM room_master_table", null).use { c -> if (c.moveToFirst()) c.getString(0) else null }
                // Та же версия — схема обязана совпасть.
                if (hash == null || (backup.version == currentVersion && hash != currentHash)) throw BackupFormatException(Reason.NOT_A_BACKUP)
                // Более старую версию обновят миграции Room при открытии — но только если цепочка до текущей есть.
                // Иначе Room упадёт на каждом запуске уже после подмены файла.
                if (!AppDatabase.hasMigrationPath(backup.version, currentVersion)) throw BackupFormatException(Reason.NOT_A_BACKUP)
                val integrity = backup.rawQuery("PRAGMA integrity_check", null).use { c -> if (c.moveToFirst()) c.getString(0) else null }
                if (integrity != "ok") throw BackupFormatException(Reason.INCONSISTENT)
            }
        } catch (e: BackupFormatException) {
            throw e
        } catch (e: Exception) {
            throw BackupFormatException(Reason.NOT_A_BACKUP, e)
        }
    }

    private companion object {
        val SQLITE_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
    }
}
