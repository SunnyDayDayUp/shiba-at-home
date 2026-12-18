package com.example.virtualdogwalk.p4e7a91c2

import com.example.virtualdogwalk.p4e7a91c2.content.HomeStage
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.*
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.platform.resize.ContainerResizeType
import androidx.compose.ui.Modifier

fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        val room=RoomControls()
        if(BuildConfig.ROOM_MR){
            WindowContainer(ROOM_PANEL,form=Form.Planar,
                defaultSize=WindowContainerSize(width=780.dp,height=460.dp),
                resizeType=ContainerResizeType.ContentMinSize,
                enableMaterialBackground=true){
                PicoTheme { room.Window(Modifier.windowConstraints(minWidth=680.dp,minHeight=320.dp)) }
            }
        }
        DefaultStage {
            PicoTheme {
                when {
                    BuildConfig.ROOM_MR -> room.RoomStage()
                    BuildConfig.PARK_SIM -> ParkStage()
                    else -> HomeStage()
                }
            }
        }
    }
