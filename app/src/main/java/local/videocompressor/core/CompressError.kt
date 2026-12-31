package local.videocompressor.core

/**
 * 圧縮できなかった理由。
 *
 * @param message 画面に大きく出す日本語の説明
 * @param detail 原因を調べるための細かい情報（英語まじり）
 */
class CompressError(override val message: String, val detail: String? = null, cause: Throwable? = null) :
    Exception(message, cause)

/** Media3 のエラー番号を日本語にする。番号は ExportException.ERROR_CODE_* */
object ErrorText {
    /** 別の方式（H.264 など）でやり直せば、うまくいくかもしれない失敗か */
    fun canRetry(code: Int): Boolean = code == 1001 || code in 3001..3003 || code in 4001..4003 || code == 5001

    fun of(code: Int, noSpace: Boolean): String = when {
        noSpace -> NO_SPACE
        code == 2005 -> "元の動画が見つかりませんでした。消されたか、移された可能性があります。"
        code == 2006 -> "元の動画を読む許可がありませんでした。もう一度、動画を選び直してください。"
        code in 2000..2999 -> "動画の読み書きの途中で失敗しました。元の動画が開けるか確かめてください。"
        code in 3001..3003 -> "この動画の形式を、このスマホでは読み取れませんでした。"
        code in 4001..4003 -> "このスマホの圧縮機能（エンコーダー）が、この動画に対応できませんでした。"
        code == 5001 -> "映像の変換（縮小や色の変換）の途中で失敗しました。"
        code == 6001 -> "音声の処理の途中で失敗しました。"
        code == 7002 -> "圧縮が途中で止まったままになったので、中止しました。ほかのアプリを閉じて、もう一度試してください。"
        code in 7001..7999 -> "圧縮した動画を書き込む途中で失敗しました。空き容量を確かめてください。"
        else -> "圧縮の途中で、思わぬ失敗が起きました。"
    }

    const val NO_SPACE = "スマホの空き容量が足りません。いらないファイルを消してから、もう一度試してください。"
}
