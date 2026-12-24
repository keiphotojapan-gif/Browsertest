package com.example.data

import androidx.compose.ui.graphics.Color

/**
 * STRICTLY demoted to Offline Help / Error Fallback & Reader sample copy.
 * Never shown as default startup content or reused as tab thumbnails.
 * Initial bookmarks & history are intentionally EMPTY (zero pre-seeded vendor URLs).
 */
object DemoPageCatalog {
    fun offlineFallbackPage(url: String, errorReason: String? = null): DemoPage {
        val host = extractHost(url)
        val neutralTone = Color(0xFF4A4A4F)
        val subtitleText = if (!errorReason.isNullOrBlank()) {
            "ページを読み込めませんでした（$errorReason）。通信状況を確認の上、再試行するか外部ブラウザで開いてください。"
        } else {
            "このページはリーダー表示またはオフラインフォールバックで開いています。"
        }
        return DemoPage(
            url = url,
            host = host,
            title = host,
            subtitle = subtitleText,
            category = if (!errorReason.isNullOrBlank()) "CONNECTION UNAVAILABLE" else "READER FALLBACK",
            readTime = "offline fallback",
            author = host,
            themeColor = neutralTone,
            accentColor = neutralTone,
            sections = listOf(
                ArticleSection(
                    heading = "接続トラブル時のヒント",
                    body = "Wi-Fi・モバイル通信の状態や、対象サイトが HTTPS 接続・埋め込み制限に対応しているか確認してください。SSL証明書エラーが発生したサイトは安全のため自動遮断されます。",
                    specPairs = listOf(
                        "対象URL" to url,
                        "ホスト" to host,
                        "状態" to (errorReason ?: "リーダー表示"),
                        "保護方針" to "HTTPS強制 / SSL遮断有効",
                    ),
                ),
            ),
        )
    }

    /** Clean initial state: zero pre-seeded Apple/Android/GitHub bookmarks. */
    fun initialBookmarks(): List<BookmarkEntry> = emptyList()

    /** Clean initial state: zero pre-seeded browsing history. */
    fun initialHistory(): List<HistoryEntry> = emptyList()
}
