// ============================================================================================
// Paste the top-level section near the top of the app module's build.gradle.kts, after the
// plugins block. Add `import java.util.Properties` to the file's imports.
// ============================================================================================

// Release signing credentials. Locally they come from a gitignored keystore.properties at the
// repo root; in CI the same four values arrive as environment variables. Both lookups are
// configuration-cache safe. When neither source supplies them the release build stays unsigned,
// so a fresh clone can still verify that a release build compiles.
val keystoreProperties: Map<String, String> = providers.fileContents(
    rootProject.layout.projectDirectory.file("keystore.properties")
).asText.map { text ->
    Properties().apply { load(text.reader()) }
        .entries.associate { (key, value) -> key.toString() to value.toString() }
}.getOrElse(emptyMap())

fun signingValue(propertyName: String, environmentName: String): String? =
    keystoreProperties[propertyName]?.takeIf { it.isNotBlank() }
        ?: providers.environmentVariable(environmentName).orNull?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingValue("storeFile", "KEYSTORE_FILE")
val releaseStorePassword = signingValue("storePassword", "KEYSTORE_PASSWORD")
val releaseKeyAlias = signingValue("keyAlias", "KEY_ALIAS")
val releaseKeyPassword = signingValue("keyPassword", "KEY_PASSWORD")
val hasReleaseSigning = releaseStoreFile != null && releaseStorePassword != null &&
        releaseKeyAlias != null && releaseKeyPassword != null

// The one value a release PR edits. versionCode is derived from it so the two can never drift:
// 1.2.3 -> base + 1020399, 2.0-rc.1 -> base + 2000061. Each version reserves slots 1..98 for
// pre-releases (alpha.1..30 -> 1..30, beta.1..30 -> 31..60, rc.1..38 -> 61..98) and 99 for the
// final release, so pre-release builds always sort below the final release. Play only requires
// codes to increase, so gaps are harmless - but a published code is retired forever, so
// versionCodeBase may only ever go up.
val appVersionName = "__VERSION_NAME__"
val versionCodeBase = __VERSION_CODE_BASE__
val appVersionCode: Int = run {
    val match = Regex("""^(\d+)\.(\d+)(?:\.(\d+))?(?:-(alpha|beta|rc)\.([1-9]\d*))?$""")
        .matchEntire(appVersionName)
        ?: error(
            "versionName must be MAJOR.MINOR[.PATCH] or MAJOR.MINOR[.PATCH]-(alpha|beta|rc).N, " +
                "was \"$appVersionName\""
        )
    val major = match.groupValues[1].toLongOrNull()
        ?: error("major version is out of range in \"$appVersionName\"")
    val minor = match.groupValues[2].toLongOrNull()
        ?: error("minor version is out of range in \"$appVersionName\"")
    val patch = match.groupValues[3].ifEmpty { "0" }.toLongOrNull()
        ?: error("patch version is out of range in \"$appVersionName\"")
    require(minor < 100L && patch < 100L) {
        "minor and patch must each stay under 100 to keep versionCode ordered, was \"$appVersionName\""
    }
    val channel = match.groupValues[4]
    val prereleaseNum = match.groupValues[5].toLongOrNull() ?: 0L
    val prereleaseSlot = when (channel) {
        "" -> 99L
        "alpha" -> {
            require(prereleaseNum in 1L..30L) {
                "alpha pre-release number must be 1..30, was \"$appVersionName\""
            }
            prereleaseNum
        }
        "beta" -> {
            require(prereleaseNum in 1L..30L) {
                "beta pre-release number must be 1..30, was \"$appVersionName\""
            }
            30L + prereleaseNum
        }
        "rc" -> {
            require(prereleaseNum in 1L..38L) {
                "rc pre-release number must be 1..38, was \"$appVersionName\""
            }
            60L + prereleaseNum
        }
        else -> error("Unsupported pre-release channel \"$channel\" in \"$appVersionName\"")
    }
    val computedCode = versionCodeBase.toLong() +
        major * 1_000_000L + minor * 10_000L + patch * 100L + prereleaseSlot
    require(computedCode in 1L..2_100_000_000L) {
        "Derived versionCode $computedCode must be between 1 and 2,100,000,000 for \"$appVersionName\""
    }
    computedCode.toInt()
}

// Read by the release workflow to check the pushed tag against the build file, so the check
// does not depend on how the version literal happens to be formatted.
tasks.register("printVersionName") {
    val versionName = appVersionName
    doLast { println(versionName) }
}

// ============================================================================================
// Inside android { ... }
// ============================================================================================

//  defaultConfig {
//      versionCode = appVersionCode
//      versionName = appVersionName
//  }
//
//  signingConfigs {
//      if (hasReleaseSigning) {
//          create("release") {
//              storeFile = file(releaseStoreFile!!)
//              storePassword = releaseStorePassword
//              keyAlias = releaseKeyAlias
//              keyPassword = releaseKeyPassword
//          }
//      }
//  }
//
//  buildTypes {
//      release {
//          if (hasReleaseSigning) {
//              signingConfig = signingConfigs.getByName("release")
//          }
//      }
//  }
