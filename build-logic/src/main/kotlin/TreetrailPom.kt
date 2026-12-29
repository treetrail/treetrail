import org.gradle.api.Project
import org.gradle.api.publish.maven.MavenPom

/** The repository on GitHub, named in the POMs and the SBOMs. */
const val REPOSITORY_URL = "https://github.com/treetrail/treetrail"

/** What the POM of every published module says: name, description, license, developer and repository. */
fun MavenPom.treetrail(project: Project) {
    name.set(project.name)
    description.set(project.provider { project.description })
    url.set(REPOSITORY_URL)
    inceptionYear.set("2026")
    licenses {
        license {
            name.set("The Apache License, Version 2.0")
            url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
            distribution.set("repo")
        }
    }
    developers {
        developer {
            id.set("christoph-sens")
            name.set("Christoph Sens")
            url.set("https://github.com/christoph-sens")
        }
    }
    scm {
        url.set(REPOSITORY_URL)
        connection.set("scm:git:$REPOSITORY_URL.git")
        developerConnection.set("scm:git:ssh://git@github.com/treetrail/treetrail.git")
    }
    issueManagement {
        system.set("GitHub")
        url.set("$REPOSITORY_URL/issues")
    }
}
