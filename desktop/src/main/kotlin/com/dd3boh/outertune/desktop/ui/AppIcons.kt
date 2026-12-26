package com.dd3boh.outertune.desktop.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The few Material icons the app needs beyond the core set. Copying their path data
 * (Material Icons, Apache-2.0) avoids shipping the 36 MB extended icon library.
 */
object AppIcons {
    private fun icon(name: String, path: String, autoMirror: Boolean = false) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = autoMirror)
            .addPath(addPathNodes(path), fill = SolidColor(Color.Black))
            .build()

    // the Android app's own drawings (960-unit canvas)
    private fun appIcon(name: String, path: String) =
        ImageVector.Builder(name, 24.dp, 24.dp, 960f, 960f)
            .addPath(addPathNodes(path), fill = SolidColor(Color.Black))
            .build()

    val Stats by lazy {
        appIcon("Stats", "M160,800L160,440L280,440L280,800ZM420,800L420,160L540,160L540,800ZM680,800L680,560L800,560L800,800Z")
    }
    val ShuffleArrows by lazy {
        appIcon(
            "ShuffleArrows",
            "M560,800L560,720L664,720L536,592L593,535L720,662L720,560L800,560L800,800L560,800ZM216,800L160,744" +
                "L664,240L560,240L560,160L800,160L800,400L720,400L720,296L216,800ZM367,423L160,216L216,160L423,367L367,423Z"
        )
    }
    val RepeatArrows by lazy {
        appIcon(
            "RepeatArrows",
            "M280,880L120,720L280,560L336,618L274,680L680,680L680,520L760,520L760,760L274,760L336,822L280,880Z" +
                "M200,440L200,200L686,200L624,138L680,80L840,240L680,400L624,342L686,280L280,280L280,440L200,440Z"
        )
    }
    val RepeatArrowsOne by lazy {
        appIcon(
            "RepeatArrowsOne",
            "M460,600v-180h-60v-60h120v240h-60ZM280,880 L120,720l160,-160 56,58 -62,62h406v-160h80v240L274,760" +
                "l62,62 -56,58ZM200,440v-240h486l-62,-62 56,-58 160,160 -160,160 -56,-58 62,-62L280,280v160h-80Z"
        )
    }
    val PreviousTrack by lazy {
        appIcon("PreviousTrack", "M220,720L220,240L300,240L300,720L220,720ZM740,720L380,480L740,240L740,720Z")
    }
    val NextTrack by lazy {
        appIcon("NextTrack", "M660,720L660,240L740,240L740,720L660,720ZM220,720L220,240L580,480L220,720Z")
    }
    val PauseRounded by lazy {
        icon(
            "PauseRounded",
            "M8,19c1.1,0 2,-0.9 2,-2V7c0,-1.1 -0.9,-2 -2,-2s-2,0.9 -2,2v10c0,1.1 0.9,2 2,2z" +
                "M14,7v10c0,1.1 0.9,2 2,2s2,-0.9 2,-2V7c0,-1.1 -0.9,-2 -2,-2s-2,0.9 -2,2z"
        )
    }

    val Shuffle by lazy {
        icon(
            "Shuffle",
            "M10.59 9.17L5.41 4 4 5.41l5.17 5.17 1.42-1.41zM14.5 4l2.04 2.04L4 18.59 5.41 20 17.96 7.46 20 9.5V4h-5.5z" +
                "m.33 9.41l-1.41 1.41 3.13 3.13L14.5 20H20v-5.5l-2.04 2.04-3.13-3.13z"
        )
    }
    val Repeat by lazy { icon("Repeat", "M7 7h10v3l4-4-4-4v3H5v6h2V7zm10 10H7v-3l-4 4 4 4v-3h12v-6h-2v4z") }
    val RepeatOne by lazy {
        icon("RepeatOne", "M7 7h10v3l4-4-4-4v3H5v6h2V7zm10 10H7v-3l-4 4 4 4v-3h12v-6h-2v4zm-4-2V9h-1l-2 1v1h1.5v4H13z")
    }
    val VolumeUp by lazy {
        icon(
            "VolumeUp",
            "M3 9v6h4l5 5V4L7 9H3zm13.5 3c0-1.77-1.02-3.29-2.5-4.03v8.05c1.48-.73 2.5-2.25 2.5-4.02z" +
                "M14 3.23v2.06c2.89.86 5 3.54 5 6.71s-2.11 5.85-5 6.71v2.06c4.01-.91 7-4.49 7-8.77s-2.99-7.86-7-8.77z"
        )
    }
    val Pause by lazy { icon("Pause", "M6 19h4V5H6v14zm8-14v14h4V5h-4z") }
    val SkipNext by lazy { icon("SkipNext", "M6 18l8.5-6L6 6v12zM16 6v12h2V6h-2z") }
    val SkipPrevious by lazy { icon("SkipPrevious", "M6 6h2v12H6zm3.5 6l8.5 6V6z") }
    val MusicNote by lazy {
        icon("MusicNote", "M12 3v10.55c-.59-.34-1.27-.55-2-.55-2.21 0-4 1.79-4 4s1.79 4 4 4 4-1.79 4-4V7h4V3h-6z")
    }
    val Download by lazy { icon("Download", "M5 20h14v-2H5v2zM19 9h-4V3H9v6H5l7 7 7-7z") }
    val History by lazy {
        icon(
            "History",
            "M13 3c-4.97 0-9 4.03-9 9H1l3.89 3.89.07.14L9 12H6c0-3.87 3.13-7 7-7s7 3.13 7 7-3.13 7-7 7" +
                "c-1.93 0-3.68-.79-4.94-2.06l-1.42 1.42C8.27 19.99 10.51 21 13 21c4.97 0 9-4.03 9-9s-4.03-9-9-9z" +
                "m-1 5v5l4.28 2.54.72-1.21-3.5-2.08V8H12z"
        )
    }
    val LibraryMusic by lazy {
        icon(
            "LibraryMusic",
            "M20 2H8c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zm-2 5h-3v5.5" +
                "c0 1.38-1.12 2.5-2.5 2.5S10 13.88 10 12.5s1.12-2.5 2.5-2.5c.57 0 1.08.19 1.5.51V5h4v2z" +
                "M4 6H2v14c0 1.1.9 2 2 2h14v-2H4V6z"
        )
    }
    val PlaylistPlay by lazy {
        icon("PlaylistPlay", "M19 9H2v2h17V9zm0-4H2v2h17V5zM2 15h13v-2H2v2zm15-2v6l5-3-5-3z", autoMirror = true)
    }
}
