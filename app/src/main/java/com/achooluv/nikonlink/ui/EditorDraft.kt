package com.achooluv.nikonlink.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.AtomicFile
import com.achooluv.nikonlink.editor.EditorTab
import com.achooluv.nikonlink.editor.PhotoEngine
import com.achooluv.nikonlink.editor.RecipeCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.*
import java.util.zip.*

internal data class EditorDraft(val document: EditorSnapshot, val prompt: String, val ratio: String, val resolution: String)

/** One user-requested private draft. Keep a URI for the original, PNG for generated content. */
internal object DraftStore {
    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "studio-v1.zip"))
    fun exists(context: Context) = file(context).baseFile.exists()
    fun delete(context: Context) = file(context).delete()

    suspend fun save(context: Context, draft: EditorDraft) = withContext(Dispatchers.IO) {
        val doc = draft.document
        doc.uri?.let { uri ->
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        val target = file(context)
        val stream = target.startWrite()
        try {
            // AtomicFile owns the descriptor; finish the ZIP before committing its stream.
            val sink = object : FilterOutputStream(stream) {
                override fun close() = flush()
                override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
            }
            ZipOutputStream(BufferedOutputStream(sink)).use { zip ->
                zip.setLevel(0)
                val assets = (doc.aiLayers.map { it.bitmap } + doc.aiAttachments.map { it.bitmap }).distinct().filterNot { it === doc.baseBitmap }
                zip.putNextEntry(ZipEntry("document"))
                with(DataOutputStream(zip)) {
                    RecipeCodec.write(this, doc.state)
                    writeUTF(doc.uri?.toString().orEmpty()); writeUTF(doc.activeTab.name); writeUTF(doc.selectedAiLayerId.orEmpty())
                    writeUTF(draft.prompt); writeUTF(draft.ratio); writeUTF(draft.resolution)
                    writeInt(assets.size)
                    writeInt(doc.aiLayers.size)
                    doc.aiLayers.forEach { layer ->
                        writeUTF(layer.id); writeUTF(layer.name); writeInt(assets.indexOf(layer.bitmap)); writeUTF(layer.role.name)
                        writeBoolean(layer.visible); writeFloat(layer.opacity); writeBoolean(layer.sourceOriginal)
                        writeFloat(layer.scale); writeFloat(layer.angle); writeFloat(layer.dx); writeFloat(layer.dy)
                        writeBoolean(layer.mask != null)
                        layer.mask?.let { RecipeCodec.writeMask(this, it) }
                    }
                    writeInt(doc.aiAttachments.size)
                    doc.aiAttachments.forEach { writeUTF(it.id); writeUTF(it.label); writeBoolean(it.canvas); writeInt(assets.indexOf(it.bitmap)) }
                    flush()
                }
                zip.closeEntry()
                assets.forEachIndexed { i, bitmap ->
                    zip.putNextEntry(ZipEntry("$i.png"))
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, zip))
                    zip.closeEntry()
                }
            }
            target.finishWrite(stream)
        } catch (e: Throwable) {
            target.failWrite(stream)
            throw e
        }
    }

    suspend fun load(context: Context) = withContext(Dispatchers.IO) {
        ZipFile(file(context).baseFile).use { zip ->
            DataInputStream(zip.getInputStream(zip.getEntry("document")).buffered()).use { input -> with(input) {
                val version = readInt()
                val state = RecipeCodec.read(this, version)
                val uri = readUTF().takeIf { it.isNotBlank() }?.let(Uri::parse)
                val original = uri?.let { PhotoEngine.decode(context, it, 1440) ?: error("无法访问原图，请确认原图未被删除或移动") }
                val tab = EditorTab.valueOf(readUTF())
                val selected = readUTF().ifBlank { null }
                val prompt = readUTF(); val ratio = readUTF(); val resolution = readUTF()
                val assets = List(readInt()) { i ->
                    zip.getInputStream(zip.getEntry("$i.png")).use { checkNotNull(BitmapFactory.decodeStream(it)) }
                }
                fun asset(index: Int) = if (index == -1) checkNotNull(original) else assets[index]
                val layers = List(readInt()) {
                    AiCanvasLayer(readUTF(), readUTF(), asset(readInt()), AiLayerRole.valueOf(readUTF()), readBoolean(), readFloat(),
                        sourceOriginal = readBoolean(), scale = readFloat(), angle = readFloat(), dx = readFloat(), dy = readFloat(),
                        mask = if (readBoolean()) RecipeCodec.readMask(this, version) else null)
                }
                val refs = List(readInt()) {
                    val id = readUTF(); val label = readUTF(); val canvas = readBoolean()
                    AiAttachment(id, asset(readInt()), label, canvas)
                }
                EditorDraft(EditorSnapshot(uri, tab, original, state, false, false, layers, selected, refs), prompt, ratio, resolution)
            } }
        }
    }
}
