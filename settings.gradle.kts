pluginManagement {
  repositories {
    google()
    mavenCentral()
    gradlePluginPortal()
  }
}

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    // kethereum artifacts bundled in-repo; the folder keeps the name it had when it also held the VK SDK
    maven { url = uri("${rootDir}/libs/vk-maven") }
    google()
    mavenCentral()
    // kethereum artifacts bundled in-repo; the folder keeps the name it had when it also held the VK SDK
    maven { url = uri("${rootDir}/libs/vk-maven") }
    maven { url = uri("https://jitpack.io") }
    maven { url = uri("https://dl.bintray.com/asf/asf") }
    maven { url = uri("https://dl.bintray.com/aptoide/Aptoide") }
    maven { url = uri("https://s01.oss.sonatype.org/content/repositories/snapshots") }
    // needed for pincode Lollipin
    maven { url = uri("https://github.com/omadahealth/omada-nexus/raw/master/release") }
  }
}

val (projects, modules) = rootDir.projectsAndModules()
println("Projects:\n\t- ${projects.sortedBy { it }.joinToString("\n\t- ") { it }}")
println("Modules:\n\t- ${modules.sortedBy { it }.joinToString("\n\t- ") { it }}")

for (project in projects) includeBuild(project)
for (module in modules) include(module)


fun File.projectsAndModules(): Pair<Set<String>, Set<String>> {
  val blacklist = setOf(
    ".git",
    ".gradle",
    ".idea",
    "buildSrc",
    "config",
    "build",
    "src"
  )

  // Hidden folders are tooling, never modules: a git worktree under .claude/ holds a full copy
  // of the project and would otherwise be included, which fails the build.
  fun File.childrenDirectories() =
    listFiles { _, name -> name !in blacklist && !name.startsWith(".") }
    ?.filter { it.isDirectory }
    .orEmpty()

  fun File.isProject() = File(this, "settings.gradle.kts").exists() ||
      File(this, "settings.gradle").exists()

  fun File.isModule() = !isProject() &&
      (File(this, "build.gradle.kts").exists() || File(this, "build.gradle").exists())


  val modules = mutableSetOf<String>()
  val projects = mutableSetOf<String>()

  fun File.find(name: String? = null, includeModules: Boolean = true): List<File> {
    return childrenDirectories().flatMap {
      val newName = (name ?: "") + it.name
      when {
        it.isProject() -> {
          projects += newName
          it.find("$newName:", includeModules = false)
        }

        it.isModule() && includeModules -> {
          modules += ":$newName"
          it.find("$newName:")
        }

        else -> it.find("$newName:")
      }
    }
  }

  find()

  // we need to replace here since some Projects have a Module as a parent folder
  val formattedProjects = projects.map { it.replace(":", "/") }.toSet()
  return Pair(formattedProjects, modules)
}