package com.arcticfoxapps.peeriche

import kotlinx.coroutines.flow.MutableStateFlow

internal data class SubtitleDisplayChoice(val mediaId: String="",val mode: String="auto")
internal object SubtitleDisplaySelection {
    val choice=MutableStateFlow(SubtitleDisplayChoice())
    fun select(mediaId: String,mode: String) { choice.value=SubtitleDisplayChoice(mediaId,mode) }
    fun newMedia(mediaId: String) { if(choice.value.mediaId!=mediaId) select(mediaId,"auto") }
}
internal fun displaysLocalTranslation(choice: SubtitleDisplayChoice,mediaId: String,enabled: Boolean): Boolean =
    enabled && (choice.mediaId!=mediaId || choice.mode!="original")
