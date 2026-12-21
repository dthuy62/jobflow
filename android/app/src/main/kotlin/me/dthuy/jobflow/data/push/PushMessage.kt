package me.dthuy.jobflow.data.push

/** A push from the server: the contract's `PushMessage`, an FCM data message whose values are all text. */
sealed interface PushMessage {
    /** The latest preferences are matched: sync, show nothing. */
    data object FeedReady : PushMessage

    /** After a scheduled scan: [count] matches the user has not seen, the feed's new count. */
    data class NewMatches(val count: Int) : PushMessage

    companion object {
        /** Null for a type this build does not know or a malformed message: a newer server may send new types. */
        fun parse(data: Map<String, String>): PushMessage? = when (data["type"]) {
            "feed_ready" -> FeedReady
            "new_matches" -> data["count"]?.toIntOrNull()?.takeIf { it > 0 }?.let(::NewMatches)
            else -> null
        }
    }
}

/** This install's FCM registration token. The FCM SDK keeps and renews it; only the adapter knows the SDK. */
fun interface PushTokenSource {
    /** Null if it cannot be read right now, for example without Google Play services. */
    suspend fun token(): String?
}
