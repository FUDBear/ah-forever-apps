package com.tms.ahforever.app

import android.content.Context
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.firestore
import com.google.firebase.firestore.firestoreSettings
import com.google.firebase.firestore.memoryCacheSettings
import com.tms.ahforever.data.FarmFeed
import com.tms.ahforever.data.FarmSource
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The farm list in Firestore: one document, `content/farms`, that anyone can read and only
 * `tools/farms-publish` writes. One read per refresh.
 */
class FirestoreFarmSource private constructor() : FarmSource {
    companion object {
        /** Null when the app was built without Firebase's settings file. */
        fun make(context: Context): FirestoreFarmSource? {
            if (FirebaseApp.getApps(context).isEmpty()) return null
            // The app keeps its own copy of the list (FarmFeedCache), so Firestore doesn't need a second one on disk.
            runCatching { Firebase.firestore.firestoreSettings = firestoreSettings { setLocalCacheSettings(memoryCacheSettings {}) } }
            return FirestoreFarmSource()
        }
    }

    override suspend fun fetch(): FarmFeed = suspendCancellableCoroutine { next ->
        Firebase.firestore.collection("content").document("farms").get(Source.SERVER)
            .addOnSuccessListener { document ->
                val farms = document.getString("farms")
                if (farms == null) {
                    next.resumeWithException(IllegalStateException("The farm document has no list"))
                } else {
                    val switches = (document.get("active") as? Map<*, *>).orEmpty()
                        .mapNotNull { (id, on) -> if (id is String && on is Boolean) id to on else null }.toMap()
                    next.resume(FarmFeed(farms, document.getString("drops"), switches, document.getString("artBase"),
                        document.getLong("version")?.toInt()))
                }
            }
            .addOnFailureListener { next.resumeWithException(it) }
    }
}
