package de.duplikato.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder

class DuplikatoApp : Application(), ImageLoaderFactory {
    // Vorschaubilder auch für Videos (erstes Einzelbild).
    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .components { add(VideoFrameDecoder.Factory()) }
            .crossfade(true)
            .build()
}
