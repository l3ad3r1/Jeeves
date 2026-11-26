package com.hermes.agent.data.postoffice

/**
 * Which in-app conversation a Post Office mail is filed into.
 *
 * Mirrors `persist_target()` in the Post Office daemon (ai-postoffice/postoffice.py), which is
 * what names the conversation when the courier pushes mail to HermesApiServer: one
 * conversation per thread, id `po-<slug>`, title `PO: <thread>`; unthreaded mail goes to
 * `po-inbox` / "Post Office". Keeping the rule identical means a mail lands in the same
 * conversation whether it arrives by push or by pull.
 */
object PostOfficeMapping {
    private val NON_SLUG = Regex("[^a-z0-9]+")

    fun conversationId(thread: String?): String {
        val slug = NON_SLUG.replace(thread.orEmpty().trim().lowercase(), "-").trim('-')
        return if (slug.isNotEmpty()) "po-$slug" else "po-inbox"
    }

    fun title(thread: String?): String {
        val t = thread.orEmpty().trim()
        return if (t.isNotEmpty()) "PO: $t" else "Post Office"
    }

    /** Stable message id for a feed item, so the same mail can never be stored under two ids. */
    fun messageId(sourceId: String): String = "pomail-$sourceId"
}
