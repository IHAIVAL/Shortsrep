package app.template.patches.shared

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

object Constants {
    val COMPATIBILITY_YOUTUBE = Compatibility(
        name = "YouTube",
        packageName = "com.google.android.youtube",
        apkFileType = ApkFileType.APK_REQUIRED,
        appIconColor = 0xFF0033,
        targets = listOf(
            // The stable version of Morphe patches 2.9.0. Checked against its code.
            AppTarget(
                version = "21.40.166",
                minSdk = 29
            ),
            // The stable version of Morphe patches 2.7.0. Checked against its code.
            AppTarget(
                version = "21.35.448",
                minSdk = 29
            ),
            // The version the patches were first written for (Morphe patches 2.4.0).
            AppTarget(
                version = "21.30.216",
                minSdk = 29
            )
        )
    )
}
