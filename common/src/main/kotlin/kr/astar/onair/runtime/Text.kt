package kr.astar.onair.runtime

import java.math.BigDecimal

/** 1000.0 -> "1000", 4.99 -> "4.99". 큰 금액도 지수 표기 없이 씁니다. */
fun formatAmount(amount: Double): String =
    BigDecimal.valueOf(amount).stripTrailingZeros().toPlainString()

private val chzzkEmote = Regex("""\{:[^{}:\s]+:\}""")
// 글자가 하나 이상 있어야 이모티콘으로 봅니다. "12:30:45" 같은 시각은 제외합니다.
private val youtubeEmote = Regex("""\{:[^{}:\s]+:\}|:(?=[\w-]*[A-Za-z_])[\w-]+:""")

/** 채팅 본문을 이모티콘 위치에서 나눕니다. 조각 사이마다 이모티콘이 하나씩 있습니다. */
fun splitEmotes(platform: StreamingPlatform, content: String): List<String> =
    content.split(if (platform == StreamingPlatform.YOUTUBE) youtubeEmote else chzzkEmote)

private val placeholder = Regex("""\{\w+\}""")

/**
 * 후원 명령어의 자리표시자를 한 번에 치환합니다. 시청자가 입력한 값 안의 `{msg}` 등은 다시 치환하지 않습니다.
 *
 * @return 콘솔 실행 여부와 명령어
 */
fun renderCommand(template: String, values: Map<String, String>): Pair<Boolean, String> {
    val console = template.startsWith("console:", true)
    val body = if (console) template.substringAfter(':').trimStart() else template
    return console to placeholder.replace(body) { values[it.value] ?: it.value }
}
