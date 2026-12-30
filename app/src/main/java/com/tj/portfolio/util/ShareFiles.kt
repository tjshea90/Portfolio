package com.tj.portfolio.util

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import java.io.File

/**
 * THE TWO HALVES OF THE CLAUDE-APP ROUND TRIP, WITHOUT DOWNLOADS (2026-09-23b).
 *
 * Tj: "anywhere there is a 'make prompt file' for the Claude app, when I press it, it
 * automatically opens up an android 'share with' menu and I can select share with new Claude
 * chat ... then the portfolio app will automatically import the data ... just from the share."
 *
 * OUT ([PromptShare]): the prompt is written to a private cache folder and handed to the share
 * sheet through a [FileProvider] URI - a read grant for one file, to whichever app Tj picks,
 * for as long as that app is using it. The Downloads copy every prompt button has always
 * written is kept alongside, as the fallback if the share sheet cannot open.
 *
 * IN ([ShareInbox]): `ShareImportActivity` copies whatever was shared into a one-file inbox
 * and hands over to `MainActivity`, which imports it and only then removes it. The copy is taken inside the receiving
 * activity because that is the only place the sender's read grant is guaranteed to hold - by
 * the time MainActivity (possibly cold-starting a whole process) gets to it, a grant tied to
 * the trampoline could already be gone. And a file on disk, rather than an Intent extra,
 * because a large answer would overflow the ~1 MB Binder limit an extra has to fit in.
 */
object PromptShare {

    /** Under `cacheDir`, and the only folder `res/xml/share_paths.xml` exposes. */
    private const val DIR = "shared"

    fun authority(ctx: Context): String = ctx.packageName + ".files"

    /**
     * Writes [body] to `cache/shared/<fileName>` (replacing an older copy at the same name,
     * the same one-file-per-prompt rule the Downloads copies follow) and returns the URI the
     * share sheet can read. Null when the write failed - the caller still has the Downloads
     * copy. Written beside and renamed, so an app reading the previous share never sees a
     * half-written file.
     */
    fun stage(ctx: Context, fileName: String, body: String): Uri? = try {
        val dir = File(ctx.cacheDir, DIR).apply { if (!exists()) mkdirs() }
        val safe = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val out = File(dir, safe)
        val tmp = File(dir, "$safe.tmp")
        tmp.writeText(body)
        if (!tmp.renameTo(out)) {
            out.delete()
            if (!tmp.renameTo(out)) error("rename failed")
        }
        FileProvider.getUriForFile(ctx, authority(ctx), out)
    } catch (e: Exception) {
        null
    }

    /**
     * The share-sheet intent for one prompt file.
     *
     * `text/plain`, not `text/markdown`: a share target declares the MIME types it accepts, and
     * plain text is the one every chat app - the Claude app included - lists. The `.md` name is
     * still what the receiving app shows, because FileProvider reports it as the display name.
     *
     * No `EXTRA_TEXT`. Some targets use the text INSTEAD of the attachment when both are
     * present, and the file is the whole point - the prompt already tells Claude everything.
     * The grant is set on the intent AND carried as ClipData, which is what makes the chooser
     * pass it on to the app that is picked.
     */
    fun chooser(uri: Uri, fileName: String, title: String = "Send to Claude"): Intent {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, fileName)
            putExtra(Intent.EXTRA_TITLE, fileName)
            clipData = ClipData.newRawUri(fileName, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, title).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}

object ShareInbox {

    /** Under `noBackupFilesDir`: a transient hand-off, never worth a cloud backup. */
    private const val DIR = "share-inbox"
    private const val PREFIX = "share-"
    private const val SUFFIX = ".txt"

    /** The action `ShareImportActivity` starts `MainActivity` with. */
    const val ACTION_IMPORT = "com.tj.portfolio.action.IMPORT_SHARED"

    /** One queued share: its file (for [done]) and its text. */
    class Item(val file: File, val text: String)

    private fun dir(ctx: Context): File =
        File(ctx.noBackupFilesDir, DIR).apply { if (!exists()) mkdirs() }

    /**
     * A QUEUE, NOT ONE FILE (full test 2026-09-23, A-9 / U-7). A single fixed file let a
     * second share that arrived before the first was drained (two quick shares on a cold
     * start) overwrite the first. Each share now gets its own file, named by arrival time so
     * [next] drains them oldest first. Written beside and renamed, so [next] never reads half.
     */
    fun put(ctx: Context, text: String): Boolean = try {
        val d = dir(ctx)
        val stamp = System.currentTimeMillis().toString().padStart(15, '0') + "-" +
            System.nanoTime().toString().takeLast(9)
        val out = File(d, PREFIX + stamp + SUFFIX)
        val tmp = File(d, PREFIX + stamp + ".tmp")
        tmp.writeText(text)
        tmp.renameTo(out)
    } catch (e: Exception) {
        false
    }

    /**
     * The oldest queued share, WITHOUT removing it - [done] removes it once its import has
     * been applied, so a process death in between re-imports it on the next start instead of
     * losing it. Unreadable files are dropped rather than blocking the queue for ever.
     */
    fun next(ctx: Context): Item? {
        val files = queued(ctx)
        for (f in files) {
            // A share nobody imported within a day is not what Tj means by "now" (R-5).
            if (System.currentTimeMillis() - f.lastModified() > MAX_AGE_MS) { f.delete(); continue }
            val text = runCatching { f.readText() }.getOrNull()
            if (text != null) return Item(f, text)
            f.delete()
        }
        return null
    }

    private const val MAX_AGE_MS = 24L * 3_600_000L

    private fun queued(ctx: Context): List<File> =
        dir(ctx).listFiles { f -> f.name.startsWith(PREFIX) && f.name.endsWith(SUFFIX) }
            ?.sortedBy { it.name } ?: emptyList()

    /** Is anything waiting to be imported? One directory listing. */
    fun hasQueued(ctx: Context): Boolean = queued(ctx).isNotEmpty()

    /** Removes a share [next] returned. False if it could not be removed. */
    fun done(item: Item): Boolean = !item.file.exists() || item.file.delete()

    /**
     * The shared text, from any of the three shapes a share arrives in:
     *   - ACTION_SEND with EXTRA_STREAM - a file shared from the Claude app or a file manager;
     *   - ACTION_VIEW with a data URI   - "Open with" on the same file;
     *   - ACTION_SEND with EXTRA_TEXT   - a chat message shared as text, which is how an answer
     *     arrives if Claude could not make a file and Tj shares its reply instead.
     * Null when there is nothing readable or it is larger than [maxChars] - which the caller
     * reports rather than importing a truncated answer.
     */
    fun readShared(ctx: Context, intent: Intent, maxChars: Int): String? {
        if (intent.action == Intent.ACTION_SEND_MULTIPLE) return readAll(ctx, intent, maxChars).firstOrNull()
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND ->
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            else -> null
        }
        val fromFile = uri?.let { readUri(ctx, it, maxChars) }
        if (fromFile != null) return fromFile.takeIf { it.length <= maxChars }
        // A share can carry the text as well as (or instead of) a file; if the file could not
        // be read, the text is the answer rather than a reason to refuse (U-7).
        return intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            ?.takeIf { it.isNotBlank() && it.length <= maxChars }
    }

    /**
     * EVERY FILE OF A SHARE (2026-09-24b) - several answer files selected and shared at once
     * (ACTION_SEND_MULTIPLE) arrive as one intent, and each is its own answer. A single-file
     * share is the one-element case of [readShared]. Files that cannot be read are skipped.
     */
    fun readAll(ctx: Context, intent: Intent, maxChars: Int): List<String> {
        val out = ArrayList<String>()
        eachShared(ctx, intent, maxChars) { out.add(it) }
        return out
    }

    /** What became of a share: [taken] of [total] files were queued. */
    class Queued(val taken: Int, val total: Int)

    /**
     * EACH FILE GOES TO DISK BEFORE THE NEXT IS READ (2026-12-30, F9). All of them used to be held
     * at once, in an app that may use 128 MB, and one that could not be read went missing without a
     * word. At most [MAX_FILES] files and [MAX_TOTAL_CHARS] characters are taken from one share.
     */
    fun queueAll(ctx: Context, intent: Intent, maxChars: Int): Queued {
        var taken = 0
        var room = MAX_TOTAL_CHARS
        val total = eachShared(ctx, intent, maxChars) { text ->
            if (taken < MAX_FILES && text.length <= room && put(ctx, text)) { taken++; room -= text.length }
        }
        return Queued(taken, total)
    }

    const val MAX_FILES = 8
    const val MAX_TOTAL_CHARS = 8_000_000

    /** Hands over the readable files one at a time and returns how many the share held. */
    private fun eachShared(ctx: Context, intent: Intent, maxChars: Int, take: (String) -> Unit): Int {
        if (intent.action != Intent.ACTION_SEND_MULTIPLE) {
            readShared(ctx, intent, maxChars)?.let(take)
            return 1
        }
        val uris = IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            ?.filterNotNull()
            ?: intent.clipData?.let { c -> (0 until c.itemCount).mapNotNull { c.getItemAt(it)?.uri } }
            ?: emptyList()
        val files = uris.distinct()
        // A failure, running out of memory included, costs that one file and no other.
        files.forEach { u -> runCatching { readUri(ctx, u, maxChars)?.takeIf { it.length <= maxChars }?.let(take) } }
        return files.size
    }

    /**
     * CONTENT URIS FROM OTHER APPS ONLY (full test 2026-09-23, U-4). This activity is exported,
     * so any installed app can send it anything: a `file://` path would be opened with THIS
     * app's own permissions - its private database included - and our own provider's URIs are
     * prompts we wrote, never answers. Bytes, capped: a UTF-8 character is at most 4 bytes, so
     * this bound can never reject a file that is within [maxChars].
     */
    private fun readUri(ctx: Context, uri: Uri, maxChars: Int): String? = uri.takeIf {
        it.scheme == android.content.ContentResolver.SCHEME_CONTENT &&
            it.authority != PromptShare.authority(ctx)
    }?.let { Storage.readText(ctx, it, maxBytes = maxChars * 4) }
}
