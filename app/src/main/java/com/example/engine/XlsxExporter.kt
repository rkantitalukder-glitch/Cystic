package com.example.engine

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.data.VaultAccountEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Pure-Kotlin OOXML .xlsx generator matching xlsx.js exactly.
 * Writes meta_vault.xlsx to Downloads (zero-permission MediaStore on Android 10+)
 * and supports FileProvider sharing.
 */
object XlsxExporter {
    private const val XLSX_MIME =
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    private const val FILE_NAME = "meta_vault.xlsx"

    private fun xmlEscape(value: String?): String {
        return (value ?: "")
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }

    private fun colLetters(colIndex: Int): String {
        var n = colIndex + 1
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.insert(0, ('A'.code + rem).toChar())
            n = (n - 1) / 26
        }
        return sb.toString()
    }

    fun buildAccountsXlsxBytes(accounts: List<VaultAccountEntity>): ByteArray {
        val header = listOf(
            "#",
            "Phone Number",
            "Password",
            "2FA Key",
            "Initial Gmail",
            "Temp Mail",
            "Username",
            "Country",
            "Created At",
        )
        val rows = mutableListOf<List<Any>>(header)
        accounts.forEachIndexed { idx, acc ->
            rows.add(
                listOf(
                    idx + 1,
                    acc.phone,
                    acc.password,
                    acc.twoFaKey,
                    acc.initialGmail,
                    acc.email,
                    acc.username,
                    acc.country.ifBlank { "US" },
                    acc.createdAt,
                )
            )
        }

        val sheetXml = buildWorksheetXml(rows)
        val contentTypes =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""" +
                """<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""" +
                """<Default Extension="xml" ContentType="application/xml"/>""" +
                """<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""" +
                """<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""" +
                """<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""" +
                """</Types>"""

        val rootRels =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
                """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>""" +
                """</Relationships>"""

        val workbookXml =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""" +
                """<sheets><sheet name="Meta Vault" sheetId="1" r:id="rId1"/></sheets>""" +
                """</workbook>"""

        val workbookRels =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
                """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>""" +
                """<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""" +
                """</Relationships>"""

        val stylesXml =
            """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                """<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""" +
                """<fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts>""" +
                """<fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills>""" +
                """<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>""" +
                """<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>""" +
                """<cellXfs count="2"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/></cellXfs>""" +
                """</styleSheet>"""

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            val entries = listOf(
                "[Content_Types].xml" to contentTypes,
                "_rels/.rels" to rootRels,
                "xl/workbook.xml" to workbookXml,
                "xl/_rels/workbook.xml.rels" to workbookRels,
                "xl/styles.xml" to stylesXml,
                "xl/worksheets/sheet1.xml" to sheetXml,
            )
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    private fun buildWorksheetXml(rows: List<List<Any>>): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("<cols>")
        sb.append("""<col min="1" max="1" width="6" customWidth="1"/>""")
        sb.append("""<col min="2" max="2" width="18" customWidth="1"/>""")
        sb.append("""<col min="3" max="3" width="18" customWidth="1"/>""")
        sb.append("""<col min="4" max="4" width="38" customWidth="1"/>""")
        sb.append("""<col min="5" max="5" width="28" customWidth="1"/>""")
        sb.append("""<col min="6" max="6" width="28" customWidth="1"/>""")
        sb.append("""<col min="7" max="7" width="18" customWidth="1"/>""")
        sb.append("""<col min="8" max="8" width="10" customWidth="1"/>""")
        sb.append("""<col min="9" max="9" width="24" customWidth="1"/>""")
        sb.append("</cols><sheetData>")

        rows.forEachIndexed { rIdx, row ->
            val rowNum = rIdx + 1
            sb.append("""<row r="$rowNum">""")
            row.forEachIndexed { cIdx, cell ->
                val ref = "${colLetters(cIdx)}$rowNum"
                if (cell is Number) {
                    sb.append("""<c r="$ref"><v>$cell</v></c>""")
                } else {
                    val styleAttr = if (rIdx == 0) """ s="1"""" else ""
                    sb.append(
                        """<c r="$ref" t="inlineStr"$styleAttr><is><t xml:space="preserve">${xmlEscape(cell.toString())}</t></is></c>"""
                    )
                }
            }
            sb.append("</row>")
        }

        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    suspend fun saveToInternalCache(context: Context, accounts: List<VaultAccountEntity>): File =
        withContext(Dispatchers.IO) {
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val file = File(exportDir, FILE_NAME)
            val bytes = buildAccountsXlsxBytes(accounts)
            FileOutputStream(file).use {
                it.write(bytes)
                it.flush()
            }
            file
        }

    suspend fun exportToDownloads(context: Context, accounts: List<VaultAccountEntity>): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bytes = buildAccountsXlsxBytes(accounts)
                saveToInternalCache(context, accounts)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val resolver = context.contentResolver
                    val existing = resolver.query(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        arrayOf(MediaStore.Downloads._ID),
                        "${MediaStore.Downloads.DISPLAY_NAME} = ?",
                        arrayOf(FILE_NAME),
                        null,
                    )
                    existing?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val id = cursor.getLong(0)
                            val uri = Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id.toString())
                            runCatching { resolver.delete(uri, null, null) }
                        }
                    }

                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, FILE_NAME)
                        put(MediaStore.Downloads.MIME_TYPE, XLSX_MIME)
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: error("Could not create Downloads entry")
                    resolver.openOutputStream(uri)?.use { out ->
                        out.write(bytes)
                        out.flush()
                    } ?: error("Could not write to Downloads")

                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    "Downloads/$FILE_NAME"
                } else {
                    val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir, "vault").apply { mkdirs() }
                    val file = File(dir, FILE_NAME)
                    FileOutputStream(file).use {
                        it.write(bytes)
                        it.flush()
                    }
                    file.absolutePath
                }
            }
        }

    suspend fun createShareIntent(context: Context, accounts: List<VaultAccountEntity>): Intent {
        val file = saveToInternalCache(context, accounts)
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = XLSX_MIME
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Meta Auto Pro Vault (${accounts.size} accounts)")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
