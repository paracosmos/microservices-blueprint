// Routes every Maven repository through the Nexus proxy (compose profile
// "nexus", repository "maven-public"). Used by the Jenkinsfile when USE_NEXUS
// is true. Dependency verification still checks every artifact's sha256.
val nexus = "http://nexus:8081/repository/maven-public/"

settingsEvaluated {
    pluginManagement.repositories.clear()
    pluginManagement.repositories.maven { url = uri(nexus) }
    dependencyResolutionManagement.repositories.clear()
    dependencyResolutionManagement.repositories.maven { url = uri(nexus) }
}

allprojects {
    repositories.clear()
    repositories.maven { url = uri(nexus) }
}
