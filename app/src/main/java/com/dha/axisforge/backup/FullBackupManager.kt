package com.dha.axisforge.backup

import android.content.Context
import android.util.Xml
import com.dha.axisforge.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Full zip backup & restore covering all app SharedPreferences XML files
 * (games library, mapping slots, overlay/FPS/crosshair/graphics settings)
 * and custom assets inside [Context.getFilesDir] (custom cursors & float icons).
 */
object FullBackupManager {

    const val SCHEMA_VERSION = 1
    private const val MANIFEST_NAME = "manifest.json"
    private const val PREFS_PREFIX = "prefs/"
    private const val ASSETS_PREFIX = "assets/"

    data class BackupSummary(
        val prefFilesCount: Int,
        val assetFilesCount: Int
    )

    data class RestoreSummary(
        val prefFilesCount: Int,
        val assetFilesCount: Int
    )

    fun exportBackup(context: Context, outputStream: OutputStream): BackupSummary {
        val prefsDir = File(context.applicationInfo.dataDir, "shared_prefs")
        return exportBackup(
            prefsDir = prefsDir,
            filesDir = context.filesDir,
            appVersion = BuildConfig.VERSION_NAME,
            outputStream = outputStream
        )
    }

    fun exportBackup(
        prefsDir: File,
        filesDir: File,
        appVersion: String,
        outputStream: OutputStream
    ): BackupSummary {
        val prefFiles = if (prefsDir.isDirectory) {
            prefsDir.listFiles { f -> f.isFile && f.name.endsWith(".xml") }
                ?.sortedBy { it.name }
                .orEmpty()
        } else {
            emptyList()
        }

        val assetFiles = mutableListOf<Pair<String, File>>()
        if (filesDir.isDirectory) {
            val baseCanonical = filesDir.canonicalFile
            filesDir.walkTopDown()
                .filter { it.isFile }
                .sortedBy { it.absolutePath }
                .forEach { file ->
                    val rel = file.canonicalFile.toRelativeString(baseCanonical).replace('\\', '/')
                    if (!rel.startsWith("..")) {
                        assetFiles.add(rel to file)
                    }
                }
        }

        val manifest = JSONObject().apply {
            put("schemaVersion", SCHEMA_VERSION)
            put("appVersion", appVersion)
            put("createdAtIso", Instant.now().toString())
            put("prefFiles", JSONArray().apply { prefFiles.forEach { put(it.name) } })
            put("assetFiles", JSONArray().apply { assetFiles.forEach { put(it.first) } })
        }

        ZipOutputStream(outputStream.buffered()).use { zos ->
            zos.putNextEntry(ZipEntry(MANIFEST_NAME))
            zos.write(manifest.toString(2).toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            for (pf in prefFiles) {
                zos.putNextEntry(ZipEntry("$PREFS_PREFIX${pf.name}"))
                pf.inputStream().buffered().use { it.copyTo(zos) }
                zos.closeEntry()
            }

            for ((rel, af) in assetFiles) {
                zos.putNextEntry(ZipEntry("$ASSETS_PREFIX$rel"))
                af.inputStream().buffered().use { it.copyTo(zos) }
                zos.closeEntry()
            }
            zos.finish()
        }

        return BackupSummary(
            prefFilesCount = prefFiles.size,
            assetFilesCount = assetFiles.size
        )
    }

    fun importBackup(context: Context, inputStream: InputStream): RestoreSummary {
        val prefsDir = File(context.applicationInfo.dataDir, "shared_prefs")
        val summary = importBackup(prefsDir, context.filesDir, inputStream)

        // Sync restored XML files into live SharedPreferences so the in-memory cache updates immediately.
        if (prefsDir.isDirectory) {
            prefsDir.listFiles { f -> f.isFile && f.name.endsWith(".xml") }.orEmpty().forEach { xmlFile ->
                val prefName = xmlFile.name.removeSuffix(".xml")
                runCatching { applyXmlToSharedPreferences(context, prefName, xmlFile) }
            }
        }
        return summary
    }

    fun importBackup(
        prefsDir: File,
        filesDir: File,
        inputStream: InputStream
    ): RestoreSummary {
        prefsDir.mkdirs()
        filesDir.mkdirs()

        val prefsCanonical = prefsDir.canonicalFile
        val filesCanonical = filesDir.canonicalFile

        var manifestBytes: ByteArray? = null
        val prefPayloads = mutableListOf<Pair<File, ByteArray>>()
        val assetPayloads = mutableListOf<Pair<File, ByteArray>>()

        ZipInputStream(inputStream.buffered()).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val name = entry.name.replace('\\', '/')
                if (entry.isDirectory) {
                    zis.closeEntry()
                    continue
                }
                when {
                    name == MANIFEST_NAME -> {
                        manifestBytes = readEntryBytes(zis)
                    }
                    name.startsWith(PREFS_PREFIX) -> {
                        val rel = name.removePrefix(PREFS_PREFIX)
                        if (rel.isEmpty() || rel.contains('/') || rel.contains("..") || !rel.endsWith(".xml")) {
                            throw IllegalArgumentException("Invalid preference entry path: $name")
                        }
                        val target = File(prefsCanonical, rel).canonicalFile
                        requireInside(prefsCanonical, target, name)
                        prefPayloads.add(target to readEntryBytes(zis))
                    }
                    name.startsWith(ASSETS_PREFIX) -> {
                        val rel = name.removePrefix(ASSETS_PREFIX)
                        if (rel.isEmpty() || rel.split('/').any { it == ".." || it.isEmpty() }) {
                            throw IllegalArgumentException("Invalid asset entry path: $name")
                        }
                        val target = File(filesCanonical, rel).canonicalFile
                        requireInside(filesCanonical, target, name)
                        assetPayloads.add(target to readEntryBytes(zis))
                    }
                }
                zis.closeEntry()
            }
        }

        val rawManifest = manifestBytes
            ?: throw IllegalArgumentException("Backup is missing $MANIFEST_NAME")
        val manifest = JSONObject(String(rawManifest, Charsets.UTF_8))
        val schema = manifest.optInt("schemaVersion", -1)
        if (schema != SCHEMA_VERSION) {
            throw IllegalArgumentException("Unsupported backup schemaVersion: $schema")
        }

        for ((target, bytes) in prefPayloads) {
            target.parentFile?.mkdirs()
            target.writeBytes(bytes)
        }
        for ((target, bytes) in assetPayloads) {
            target.parentFile?.mkdirs()
            target.writeBytes(bytes)
        }

        return RestoreSummary(
            prefFilesCount = prefPayloads.size,
            assetFilesCount = assetPayloads.size
        )
    }

    private fun readEntryBytes(zis: ZipInputStream): ByteArray {
        val baos = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = zis.read(buf)
            if (n < 0) break
            baos.write(buf, 0, n)
        }
        return baos.toByteArray()
    }

    private fun requireInside(root: File, target: File, entryName: String) {
        val rootPath = root.path.trimEnd(File.separatorChar) + File.separator
        if (!target.path.startsWith(rootPath)) {
            throw SecurityException("Zip slip detected in entry: $entryName")
        }
    }

    private fun applyXmlToSharedPreferences(context: Context, prefName: String, xmlFile: File) {
        val parser = Xml.newPullParser()
        val prefs = context.getSharedPreferences(prefName, Context.MODE_PRIVATE)
        val editor = prefs.edit().clear()

        xmlFile.inputStream().buffered().use { ins ->
            parser.setInput(ins, "UTF-8")
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    val tag = parser.name
                    val key = parser.getAttributeValue(null, "name")
                    if (!key.isNullOrEmpty()) {
                        when (tag) {
                            "string" -> editor.putString(key, parser.nextText())
                            "boolean" -> editor.putBoolean(key, parser.getAttributeValue(null, "value") == "true")
                            "int" -> parser.getAttributeValue(null, "value")?.toIntOrNull()?.let { editor.putInt(key, it) }
                            "long" -> parser.getAttributeValue(null, "value")?.toLongOrNull()?.let { editor.putLong(key, it) }
                            "float" -> parser.getAttributeValue(null, "value")?.toFloatOrNull()?.let { editor.putFloat(key, it) }
                            "set" -> {
                                val values = LinkedHashSet<String>()
                                var depth = 1
                                while (depth > 0) {
                                    event = parser.next()
                                    if (event == XmlPullParser.START_TAG && parser.name == "string") {
                                        values.add(parser.nextText())
                                    } else if (event == XmlPullParser.END_TAG && parser.name == "set") {
                                        depth--
                                    }
                                }
                                editor.putStringSet(key, values)
                            }
                        }
                    }
                }
                event = parser.next()
            }
        }
        editor.commit()
    }
}
