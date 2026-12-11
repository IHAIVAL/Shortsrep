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
            // The same versions as the Morphe YouTube patches. Fingerprints were written
            // against 21.30.216; the newer versions are not checked on a device yet, so they
            // are marked experimental.
            AppTarget(
                version = "21.47.483",
                minSdk = 29,
                isExperimental = true
            ),
            AppTarget(
                version = "21.46.524",
                minSdk = 29,
                isExperimental = true
            ),
            AppTarget(
                version = "21.45.90",
                minSdk = 29,
                isExperimental = true
            ),
            AppTarget(
                version = "21.35.448",
                minSdk = 29,
                isExperimental = true
            ),
            AppTarget(
                version = "21.30.216",
                minSdk = 29
            )
        )
    )
}
