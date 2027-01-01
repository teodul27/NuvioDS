package com.nuvio.app.features.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.Foundation.NSFileManager
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSString
import platform.Foundation.NSURL

internal actual object AiSubtitleFileStorage {
    actual suspend fun save(fileName: String, contents: String): String = withContext(Dispatchers.Default) {
        val directory = NSTemporaryDirectory() + "ai-subtitles/"
        val manager = NSFileManager.defaultManager
        if (!manager.fileExistsAtPath(directory)) {
            check(manager.createDirectoryAtPath(directory, true, null, null)) {
                "Unable to create AI subtitle cache"
            }
        }
        val path = directory + fileName
        check(NSString.create(string = contents).writeToFile(path, true, NSUTF8StringEncoding, null)) {
            "Unable to save translated subtitle"
        }
        NSURL.fileURLWithPath(path).absoluteString ?: "file://$path"
    }
}
