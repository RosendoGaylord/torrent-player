package webtor.app

/** Application-owned remote playlist metadata. No upstream Page or CDN source escapes. */
internal data class OnlinePlaylistPage(
    val page: String,
    val title: String,
    val total: Long?,
    val items: List<OnlineResult>,
    val continuation: String?,
)
