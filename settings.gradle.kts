rootProject.name = "calcount-nutrition-worker"

// While messages-schema is not published, build against the sibling checkout. CI resolves the
// published artifact from GitHub Packages instead.
if (file("../messages-schema/settings.gradle.kts").exists()) {
    includeBuild("../messages-schema")
}
