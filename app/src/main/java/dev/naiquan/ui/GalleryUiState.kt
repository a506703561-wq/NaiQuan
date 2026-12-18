package dev.naiquan.ui

import dev.naiquan.Part
import dev.naiquan.domain.model.InspectionAngle

data class GalleryUiState(
    val form:Int=1,
    val source:Boolean=false,
    val slow:Boolean=false,
    val angle:InspectionAngle=InspectionAngle.FRONT,
    val part:Part=Part.BELLY
){
    // Button captions and the action use the same destination, including wraparound.
    val nextAngle get()=InspectionAngle.entries[(angle.ordinal+1)%InspectionAngle.entries.size]
    val nextPart get()=Part.entries[(part.ordinal+1)%Part.entries.size]
}
sealed interface GalleryEvent {
    data class ChangeForm(val direction:Int): GalleryEvent
    data object ChangeAngle: GalleryEvent
    data object ChangePart: GalleryEvent
    data object ToggleSpeed: GalleryEvent
    data object Compare: GalleryEvent
}
