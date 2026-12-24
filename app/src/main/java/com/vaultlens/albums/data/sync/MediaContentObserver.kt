package com.vaultlens.albums.data.sync

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore

class MediaContentObserver(
    private val context: Context,
    private val onMediaChanged: () -> Unit
) : ContentObserver(Handler(Looper.getMainLooper())) {

    private var registered = false

    fun register() {
        if (registered) return
        val resolver = context.contentResolver
        runCatching {
            resolver.registerContentObserver(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                true,
                this
            )
            resolver.registerContentObserver(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                true,
                this
            )
            registered = true
        }
    }

    fun unregister() {
        if (!registered) return
        runCatching {
            context.contentResolver.unregisterContentObserver(this)
        }
        registered = false
    }

    override fun onChange(selfChange: Boolean) {
        super.onChange(selfChange)
        onMediaChanged()
    }

    override fun onChange(selfChange: Boolean, uri: Uri?) {
        super.onChange(selfChange, uri)
        onMediaChanged()
    }
}
