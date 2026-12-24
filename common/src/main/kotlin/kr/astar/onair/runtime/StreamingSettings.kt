package kr.astar.onair.runtime

interface StreamingSettings {
    val cimeAccessToken: String
    val cimeRefreshToken: String
    val cimeClientId: String
    val cimeClientSecret: String

    fun updateCimeTokens(accessToken: String, refreshToken: String)
}
