rootProject.name = "calcount-nutrition-worker"

// If a sibling checkout of messages-schema exists, build against it, so that unpublished changes can be tried.
// CI has no sibling checkout and resolves the published artifact from GitHub Packages instead.
if (file("../messages-schema/settings.gradle.kts").exists()) {
    includeBuild("../messages-schema")
}
