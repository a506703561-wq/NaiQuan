package dev.naiquan.ui

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class GalleryViewModel: ViewModel(){
    private val current=MutableStateFlow(GalleryUiState())
    val state=current.asStateFlow()

    fun send(action:GalleryEvent) {
        current.update { s->
            when(action){
                is GalleryEvent.ChangeForm->s.copy(form=Math.floorMod(s.form-1+action.direction,12)+1,source=false)
                GalleryEvent.Compare->s.copy(source=!s.source)
                GalleryEvent.ToggleSpeed->s.copy(slow=!s.slow)
                GalleryEvent.ChangeAngle->s.copy(angle=s.nextAngle)
                GalleryEvent.ChangePart->s.copy(part=s.nextPart)
            }
        }
    }
}
