package com.example.audio

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import java.io.File
import java.util.Locale

data class DeviceFolderEntry(
    val name: String,
    val relativePath: String,
    val subfolderCount: Int,
    val trackCount: Int
)

data class DeviceAudioFile(
    val id: String,
    val displayName: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val relativePath: String,
    val uri: Uri,
    val mimeType: String
)

data class DeviceAudioIndex(
    val knownFolders: Set<String> = emptySet(),
    val tracks: List<DeviceAudioFile> = emptyList()
)

data class FolderBreadcrumb(
    val label: String,
    val path: String
)

data class FolderBrowserSnapshot(
    val currentPath: String = "Download",
    val breadcrumbs: List<FolderBreadcrumb> = listOf(FolderBreadcrumb("Almacenamiento", "")),
    val folders: List<DeviceFolderEntry> = emptyList(),
    val audioFiles: List<DeviceAudioFile> = emptyList(),
    val hasStoragePermission: Boolean = false,
    val isScanning: Boolean = false,
    val totalIndexedTracks: Int = 0,
    val linkedFolderCount: Int = 0,
    val scanError: String? = null
)

/**
 * Real Android internal-storage and MediaStore folder/MP3 browser.
 * Preserves the full directory hierarchy under Download (and Internal Storage / linked SAF trees)
 * so users can enter subfolders organized by BPM/genre, navigate back up, and load real MP3s.
 */
object DeviceMusicBrowser {

    private const val PREFS_NAME = "dj_mixer_device_music_prefs"
    private const val KEY_LINKED_TREE_URIS = "linked_saf_tree_uris"

    private val AUDIO_EXTENSIONS = setOf(
        "mp3", "wav", "m4a", "aac", "ogg", "flac", "opus", "wma"
    )

    fun requiredAudioPermission(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    fun hasAudioPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            requiredAudioPermission()
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun persistSafTreeUri(context: Context, treeUri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Exception) {}
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getStringSet(KEY_LINKED_TREE_URIS, emptySet())?.toMutableSet()
            ?: mutableSetOf()
        existing.add(treeUri.toString())
        prefs.edit().putStringSet(KEY_LINKED_TREE_URIS, existing).apply()
    }

    fun getLinkedSafTreeUris(context: Context): List<Uri> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getStringSet(KEY_LINKED_TREE_URIS, emptySet()) ?: emptySet()
        return raw.mapNotNull { str ->
            try {
                Uri.parse(str)
            } catch (_: Exception) {
                null
            }
        }
    }

    fun createDownloadsInitialUri(): Uri {
        return Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload")
    }

    fun scanDeviceStorage(context: Context): DeviceAudioIndex {
        val folders = linkedSetOf<String>("", "Download")
        val dedupedTracks = LinkedHashMap<String, DeviceAudioFile>()

        fun registerFolderHierarchy(rawPath: String) {
            val clean = normalizePath(rawPath)
            if (clean.isEmpty()) return
            val parts = clean.split('/')
            var acc = ""
            for (part in parts) {
                acc = if (acc.isEmpty()) part else "$acc/$part"
                folders.add(acc)
            }
        }

        fun addTrack(track: DeviceAudioFile) {
            val cleanFolder = normalizePath(track.relativePath)
            registerFolderHierarchy(cleanFolder)
            val key = "${cleanFolder.lowercase(Locale.US)}/${track.displayName.lowercase(Locale.US)}"
            val normalizedTrack = track.copy(relativePath = cleanFolder)
            val prev = dedupedTracks[key]
            // Prefer MediaStore content:// URIs over raw file:// URIs when both exist
            if (prev == null || (prev.uri.scheme == "file" && normalizedTrack.uri.scheme == "content")) {
                dedupedTracks[key] = normalizedTrack
            }
        }

        val hasPerm = hasAudioPermission(context)
        if (hasPerm) {
            scanMediaStoreAudio(context, ::addTrack)
            scanMediaStoreFilesAudio(context, ::addTrack)
        }

        // Direct filesystem traversal for Download & External Storage (catches nested/empty folders
        // on API 24-29, emulators, Robolectric, or devices where FUSE exposes folders/MP3s directly)
        try {
            @Suppress("DEPRECATION")
            val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (downloadsDir != null && downloadsDir.exists() && downloadsDir.isDirectory) {
                scanDirectoryTree(
                    dir = downloadsDir,
                    currentRelPath = "Download",
                    depth = 0,
                    maxDepth = 6,
                    onFolder = ::registerFolderHierarchy,
                    onTrack = ::addTrack
                )
            }
        } catch (_: Throwable) {}

        try {
            @Suppress("DEPRECATION")
            val extRoot = Environment.getExternalStorageDirectory()
            if (extRoot != null && extRoot.exists() && extRoot.isDirectory) {
                val topEntries = extRoot.listFiles()
                if (topEntries != null) {
                    for (entry in topEntries) {
                        if (!entry.isDirectory || entry.name.startsWith(".")) continue
                        if (entry.name.equals("Android", ignoreCase = true)) continue
                        if (entry.name.equals("Download", ignoreCase = true)) continue
                        if (entry.name.equals("Music", ignoreCase = true) ||
                            entry.name.equals("Podcasts", ignoreCase = true) ||
                            entry.name.equals("Audiobooks", ignoreCase = true) ||
                            entry.name.equals("Recordings", ignoreCase = true)
                        ) {
                            scanDirectoryTree(
                                dir = entry,
                                currentRelPath = entry.name,
                                depth = 0,
                                maxDepth = 5,
                                onFolder = ::registerFolderHierarchy,
                                onTrack = ::addTrack
                            )
                        } else {
                            registerFolderHierarchy(entry.name)
                        }
                    }
                }
            }
        } catch (_: Throwable) {}

        // Also scan any persisted SAF folders (works even without READ_MEDIA_AUDIO!)
        for (treeUri in getLinkedSafTreeUris(context)) {
            scanSafDocumentTree(context, treeUri, ::registerFolderHierarchy, ::addTrack)
        }

        return DeviceAudioIndex(
            knownFolders = folders,
            tracks = dedupedTracks.values.toList()
        )
    }

    @Suppress("DEPRECATION")
    private fun scanMediaStoreAudio(
        context: Context,
        onTrack: (DeviceAudioFile) -> Unit
    ) {
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.DISPLAY_NAME)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.MIME_TYPE)
            add(MediaStore.Audio.Media.DATA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Audio.Media.RELATIVE_PATH)
            }
        }.toTypedArray()

        val extRootPrefix = safeExternalStorageRootPrefix()

        try {
            context.contentResolver.query(
                collection,
                projection,
                null,
                null,
                "${MediaStore.Audio.Media.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.Audio.Media._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                val titleCol = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val durCol = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                val mimeCol = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
                val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                } else -1

                while (cursor.moveToNext()) {
                    if (idCol < 0) continue
                    val id = cursor.getLong(idCol)
                    val dataPath = if (dataCol >= 0) cursor.getString(dataCol) else null
                    val rawName = if (nameCol >= 0) cursor.getString(nameCol) else null
                    val displayName = rawName?.takeIf { it.isNotBlank() }
                        ?: dataPath?.substringAfterLast('/')
                        ?: "audio_$id.mp3"
                    val mime = if (mimeCol >= 0) (cursor.getString(mimeCol) ?: "") else ""
                    if (!isAudioFile(displayName, mime)) continue

                    val relPathRaw = if (relCol >= 0) cursor.getString(relCol) else null
                    val resolvedFolder = resolveRelativeFolder(relPathRaw, dataPath, extRootPrefix)

                    val rawTitle = if (titleCol >= 0) cursor.getString(titleCol) else null
                    val title = rawTitle?.takeIf { it.isNotBlank() } ?: displayName.substringBeforeLast('.')
                    val rawArtist = if (artistCol >= 0) cursor.getString(artistCol) else null
                    val artist = rawArtist?.takeIf {
                        it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true)
                    } ?: "Audio Local"
                    val durationMs = if (durCol >= 0) cursor.getLong(durCol).coerceAtLeast(0L) else 0L
                    val contentUri = ContentUris.withAppendedId(collection, id)

                    onTrack(
                        DeviceAudioFile(
                            id = "ms_audio_$id",
                            displayName = displayName,
                            title = title,
                            artist = artist,
                            durationMs = durationMs,
                            relativePath = resolvedFolder,
                            uri = contentUri,
                            mimeType = mime.ifBlank { "audio/mpeg" }
                        )
                    )
                }
            }
        } catch (_: Throwable) {}
    }

    @Suppress("DEPRECATION")
    private fun scanMediaStoreFilesAudio(
        context: Context,
        onTrack: (DeviceAudioFile) -> Unit
    ) {
        val collection = MediaStore.Files.getContentUri("external")
        val projection = buildList {
            add(MediaStore.Files.FileColumns._ID)
            add(MediaStore.Files.FileColumns.DISPLAY_NAME)
            add(MediaStore.Files.FileColumns.TITLE)
            add(MediaStore.Files.FileColumns.MIME_TYPE)
            add(MediaStore.Files.FileColumns.MEDIA_TYPE)
            add(MediaStore.Files.FileColumns.DATA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Files.FileColumns.RELATIVE_PATH)
            }
        }.toTypedArray()

        val selection = "${MediaStore.Files.FileColumns.MEDIA_TYPE} = ? OR " +
            "${MediaStore.Files.FileColumns.MIME_TYPE} LIKE 'audio/%' OR " +
            "LOWER(${MediaStore.Files.FileColumns.DISPLAY_NAME}) LIKE '%.mp3'"
        val selectionArgs = arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO.toString())
        val extRootPrefix = safeExternalStorageRootPrefix()

        try {
            context.contentResolver.query(
                collection,
                projection,
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.Files.FileColumns._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val titleCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.TITLE)
                val mimeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE)
                val mediaTypeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.MEDIA_TYPE)
                val dataCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Files.FileColumns.RELATIVE_PATH)
                } else -1

                while (cursor.moveToNext()) {
                    if (idCol < 0) continue
                    val id = cursor.getLong(idCol)
                    val dataPath = if (dataCol >= 0) cursor.getString(dataCol) else null
                    val rawName = if (nameCol >= 0) cursor.getString(nameCol) else null
                    val displayName = rawName?.takeIf { it.isNotBlank() }
                        ?: dataPath?.substringAfterLast('/')
                        ?: continue
                    val mime = if (mimeCol >= 0) (cursor.getString(mimeCol) ?: "") else ""
                    if (!isAudioFile(displayName, mime)) continue

                    val relPathRaw = if (relCol >= 0) cursor.getString(relCol) else null
                    val resolvedFolder = resolveRelativeFolder(relPathRaw, dataPath, extRootPrefix)
                    val rawTitle = if (titleCol >= 0) cursor.getString(titleCol) else null
                    val title = rawTitle?.takeIf { it.isNotBlank() } ?: displayName.substringBeforeLast('.')

                    val mediaType = if (mediaTypeCol >= 0) cursor.getInt(mediaTypeCol) else -1
                    val uri = if (mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO) {
                        ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                    } else {
                        ContentUris.withAppendedId(collection, id)
                    }

                    onTrack(
                        DeviceAudioFile(
                            id = "ms_file_$id",
                            displayName = displayName,
                            title = title,
                            artist = "Audio Local",
                            durationMs = 0L,
                            relativePath = resolvedFolder,
                            uri = uri,
                            mimeType = mime.ifBlank { "audio/mpeg" }
                        )
                    )
                }
            }
        } catch (_: Throwable) {}
    }

    private fun scanDirectoryTree(
        dir: File,
        currentRelPath: String,
        depth: Int,
        maxDepth: Int,
        onFolder: (String) -> Unit,
        onTrack: (DeviceAudioFile) -> Unit
    ) {
        if (depth > maxDepth) return
        val cleanPath = normalizePath(currentRelPath)
        onFolder(cleanPath)

        val children = try {
            dir.listFiles()
        } catch (_: SecurityException) {
            null
        } ?: return

        for (child in children) {
            if (child.name.startsWith(".")) continue
            if (child.isDirectory) {
                val subPath = if (cleanPath.isEmpty()) child.name else "$cleanPath/${child.name}"
                scanDirectoryTree(child, subPath, depth + 1, maxDepth, onFolder, onTrack)
            } else if (child.isFile && isAudioFile(child.name, "")) {
                onTrack(
                    DeviceAudioFile(
                        id = "file_${child.absolutePath}",
                        displayName = child.name,
                        title = child.name.substringBeforeLast('.'),
                        artist = "Audio Local",
                        durationMs = 0L,
                        relativePath = cleanPath,
                        uri = Uri.fromFile(child),
                        mimeType = guessAudioMime(child.name)
                    )
                )
            }
        }
    }

    private fun scanSafDocumentTree(
        context: Context,
        treeUri: Uri,
        onFolder: (String) -> Unit,
        onTrack: (DeviceAudioFile) -> Unit
    ) {
        try {
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            var rootName = "Carpeta vinculada"
            context.contentResolver.query(
                rootDocUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    if (idx >= 0) {
                        cursor.getString(idx)?.takeIf { it.isNotBlank() }?.let { rootName = it }
                    }
                }
            }
            val basePath = normalizePath(
                if (rootDocId.startsWith("primary:")) rootDocId.removePrefix("primary:") else rootName
            ).ifEmpty { rootName }

            scanSafFolderRecursive(
                context = context,
                treeUri = treeUri,
                parentDocId = rootDocId,
                currentRelPath = basePath,
                depth = 0,
                maxDepth = 6,
                onFolder = onFolder,
                onTrack = onTrack
            )
        } catch (_: Throwable) {}
    }

    private fun scanSafFolderRecursive(
        context: Context,
        treeUri: Uri,
        parentDocId: String,
        currentRelPath: String,
        depth: Int,
        maxDepth: Int,
        onFolder: (String) -> Unit,
        onTrack: (DeviceAudioFile) -> Unit
    ) {
        if (depth > maxDepth) return
        onFolder(currentRelPath)

        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        val subDirs = mutableListOf<Pair<String, String>>()

        try {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)

                while (cursor.moveToNext()) {
                    if (idCol < 0 || nameCol < 0) continue
                    val docId = cursor.getString(idCol) ?: continue
                    val name = cursor.getString(nameCol) ?: continue
                    if (name.startsWith(".")) continue
                    val mime = if (mimeCol >= 0) (cursor.getString(mimeCol) ?: "") else ""

                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        val subPath = if (currentRelPath.isEmpty()) name else "$currentRelPath/$name"
                        subDirs.add(docId to subPath)
                    } else if (isAudioFile(name, mime)) {
                        val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        onTrack(
                            DeviceAudioFile(
                                id = "saf_$fileUri",
                                displayName = name,
                                title = name.substringBeforeLast('.'),
                                artist = "Audio Local",
                                durationMs = 0L,
                                relativePath = currentRelPath,
                                uri = fileUri,
                                mimeType = mime.ifBlank { guessAudioMime(name) }
                            )
                        )
                    }
                }
            }
        } catch (_: Throwable) {}

        for ((docId, subPath) in subDirs) {
            scanSafFolderRecursive(context, treeUri, docId, subPath, depth + 1, maxDepth, onFolder, onTrack)
        }
    }

    fun defaultStartPath(index: DeviceAudioIndex): String {
        val hasDownloadActivity = index.knownFolders.any {
            it.equals("Download", ignoreCase = true) ||
                it.startsWith("Download/", ignoreCase = true)
        }
        return if (hasDownloadActivity) {
            index.knownFolders.firstOrNull { it.equals("Download", ignoreCase = true) } ?: "Download"
        } else {
            ""
        }
    }

    fun parentPath(currentPath: String): String {
        val clean = normalizePath(currentPath)
        if (clean.isEmpty()) return ""
        val slash = clean.lastIndexOf('/')
        return if (slash < 0) "" else clean.substring(0, slash)
    }

    fun buildSnapshot(
        index: DeviceAudioIndex,
        requestedPath: String,
        hasStoragePermission: Boolean,
        isScanning: Boolean = false,
        linkedFolderCount: Int = 0,
        scanError: String? = null
    ): FolderBrowserSnapshot {
        val normalizedReq = normalizePath(requestedPath)
        val current = if (normalizedReq.isEmpty() || index.knownFolders.contains(normalizedReq)) {
            normalizedReq
        } else {
            defaultStartPath(index)
        }

        val immediateChildren = linkedSetOf<String>()
        for (folder in index.knownFolders) {
            if (folder.isEmpty() || folder == current) continue
            val parent = parentPath(folder)
            if (parent == current) {
                immediateChildren.add(folder)
            }
        }

        val folderEntries = immediateChildren.map { childPath ->
            val subCount = index.knownFolders.count { it != childPath && parentPath(it) == childPath }
            val trackCount = index.tracks.count {
                it.relativePath == childPath || it.relativePath.startsWith("$childPath/")
            }
            DeviceFolderEntry(
                name = childPath.substringAfterLast('/'),
                relativePath = childPath,
                subfolderCount = subCount,
                trackCount = trackCount
            )
        }.sortedWith(
            compareBy<DeviceFolderEntry>(
                { !(current.isEmpty() && it.name.equals("Download", ignoreCase = true)) },
                { it.name.lowercase(Locale.US) }
            )
        )

        val currentAudioFiles = index.tracks
            .filter { it.relativePath == current }
            .sortedBy { it.displayName.lowercase(Locale.US) }

        val breadcrumbs = buildList {
            add(FolderBreadcrumb("Almacenamiento", ""))
            if (current.isNotEmpty()) {
                var acc = ""
                for (segment in current.split('/')) {
                    acc = if (acc.isEmpty()) segment else "$acc/$segment"
                    add(FolderBreadcrumb(segment, acc))
                }
            }
        }

        return FolderBrowserSnapshot(
            currentPath = current,
            breadcrumbs = breadcrumbs,
            folders = folderEntries,
            audioFiles = currentAudioFiles,
            hasStoragePermission = hasStoragePermission,
            isScanning = isScanning,
            totalIndexedTracks = index.tracks.size,
            linkedFolderCount = linkedFolderCount,
            scanError = scanError
        )
    }

    internal fun normalizePath(path: String): String {
        return path.trim().trim('/').replace('\\', '/')
    }

    internal fun resolveRelativeFolder(
        relativePathCol: String?,
        dataPath: String?,
        externalRootPrefix: String?
    ): String {
        if (!relativePathCol.isNullOrBlank()) {
            return normalizePath(relativePathCol)
        }
        if (!dataPath.isNullOrBlank()) {
            val folderFull = dataPath.substringBeforeLast('/', "")
            if (!externalRootPrefix.isNullOrBlank() && folderFull.startsWith(externalRootPrefix)) {
                return normalizePath(folderFull.removePrefix(externalRootPrefix))
            }
            val emulatedIdx = folderFull.indexOf("/emulated/")
            if (emulatedIdx >= 0) {
                val afterEmulated = folderFull.substring(emulatedIdx + "/emulated/".length)
                val slash = afterEmulated.indexOf('/')
                if (slash >= 0) {
                    return normalizePath(afterEmulated.substring(slash + 1))
                }
            }
            return normalizePath(folderFull.substringAfterLast('/'))
        }
        return ""
    }

    private fun safeExternalStorageRootPrefix(): String? {
        return try {
            @Suppress("DEPRECATION")
            val root = Environment.getExternalStorageDirectory()?.absolutePath?.trimEnd('/')
            if (root.isNullOrBlank()) null else "$root/"
        } catch (_: Throwable) {
            null
        }
    }

    internal fun isAudioFile(name: String, mimeType: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext in AUDIO_EXTENSIONS) return true
        if (mimeType.startsWith("audio/", ignoreCase = true)) return true
        return false
    }

    private fun guessAudioMime(name: String): String {
        return when (name.substringAfterLast('.', "").lowercase(Locale.US)) {
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "m4a", "aac" -> "audio/mp4"
            "ogg", "opus" -> "audio/ogg"
            "flac" -> "audio/flac"
            else -> "audio/*"
        }
    }
}
