val awsRegionsVersion = "1.2.0"
val caseInsensitiveVersion = "1.5.0"
val catsEffectVersion = "3.7.1"
val catsVersion = "2.13.0"
val circeVersion = "0.14.17"
val circeYamlVersion = "0.16.1"
val enumeratumVersion = "1.9.9"
val fs2Version = "3.16.0"
val http4sAwsVersion = "6.7.0"
val http4sVersion = "0.23.39"
val ip4sVersion = "3.8.0"
val munitCatsEffectVersion = "2.2.1"
val refinedVersion = "0.11.4"
val scalaCheckEffectMunitVersion = "2.1.0"
val squantsVersion = "1.8.3"
val vaultVersion = "3.7.0"

val scala212 = "2.12.21"
val scala213 = "2.13.18"
val scala3 = "3.3.9"

inThisBuild(
  Seq(
    crossScalaVersions := Seq(scala212, scala213, scala3),
    developers := List(tlGitHubDev("vlovgr", "Viktor Rudebeck")),
    doctestTestFramework := DoctestTestFramework.Munit,
    githubWorkflowBuild := Seq(
      WorkflowStep.Sbt(
        List(
          "++ ${{ matrix.scala }} headerCheckAll",
          "++ ${{ matrix.scala }} scalafmtCheckAll",
          "project /",
          "scalafmtSbtCheck"
        ),
        name = Some("Check headers and formatting")
      ),
      WorkflowStep.Sbt(
        List(
          "++ ${{ matrix.scala }} test",
          "++ ${{ matrix.scala }} mimaReportBinaryIssues",
          "++ ${{ matrix.scala }} doc"
        )
      )
    ),
    githubWorkflowBuildMatrixExclusions +=
      MatrixExclude(Map("project" -> "rootNative", "scala" -> "2.12")),
    githubWorkflowBuildSbtStepPreamble := Seq("project ${{ matrix.project }}"),
    githubWorkflowJavaVersions := Seq(JavaSpec.temurin("21")),
    githubWorkflowOSes := Seq("ubuntu-latest"),
    homepage := Some(url("https://cir.is")),
    licenses := Seq("MIT License" -> url("http://www.opensource.org/licenses/mit-license.php")),
    mimaBinaryIssueFilters ++= {
      import com.typesafe.tools.mima.core._
      Seq(
        ProblemFilters.exclude[IncompatibleMethTypeProblem](
          "ciris.http4s.aws.AwsSsmParameters.fromSigningClient"
        )
      )
    },
    organization := "is.cir",
    organizationHomepage := Some(url("https://cir.is")),
    organizationName := "Ciris",
    scalaVersion := scala3,
    startYear := Some(2017),
    tlBaseVersion := "3.15",
    tlSiteKeepFiles := false,
    tlSitePublishBranch := Some("main")
  )
)

lazy val root = tlCrossRootProject
  .aggregate(core, circe, circeYaml, enumeratum, http4s, http4sAws, refined, squants, unidocs)
  .settings(
    headerSettings,
    crossScalaVersions := Nil,
    scalaVersion := (ThisBuild / scalaVersion).value
  )

lazy val core = crossProject(JSPlatform, JVMPlatform, NativePlatform)
  .in(file("modules/core"))
  .settings(
    name := "ciris",
    libraryDependencies ++= Seq(
      "org.typelevel" %%% "cats-core" % catsVersion,
      "org.typelevel" %%% "cats-effect-kernel" % catsEffectVersion,
      "org.typelevel" %%% "cats-kernel" % catsVersion
    ),
    moduleSettings,
    scalacOptions ++= {
      if (scalaVersion.value.startsWith("2.13")) Seq("-Wconf:cat=lint-overload&msg=mistake:s")
      else Seq()
    },
    headerSources / excludeFilter :=
      HiddenFileFilter ||
        "*GeneralDigest.scala" ||
        "*Pack.scala" ||
        "*SHA1Digest.scala"
  )
  .jsSettings(doctestGenTests := Seq.empty)
  .nativeSettings(nativeSettings)

lazy val circe = crossProject(JSPlatform, JVMPlatform, NativePlatform)
  .in(file("modules/circe"))
  .dependsOn(core)
  .settings(
    name := "ciris-circe",
    libraryDependencies ++= Seq(
      "io.circe" %%% "circe-core" % circeVersion,
      "io.circe" %%% "circe-parser" % circeVersion,
      "org.typelevel" %%% "cats-core" % catsVersion
    ),
    moduleSettings
  )
  .nativeSettings(nativeSettings)

lazy val circeYaml = project
  .in(file("modules/circe-yaml"))
  .dependsOn(core.jvm)
  .settings(
    name := "ciris-circe-yaml",
    libraryDependencies ++= Seq(
      "io.circe" %%% "circe-core" % circeVersion,
      "io.circe" %% "circe-yaml" % circeYamlVersion,
      "org.typelevel" %%% "cats-core" % catsVersion
    ),
    moduleSettings,
    withoutScala212
  )

lazy val enumeratum = crossProject(JSPlatform, JVMPlatform, NativePlatform)
  .in(file("modules/enumeratum"))
  .dependsOn(core)
  .settings(
    name := "ciris-enumeratum",
    libraryDependencies ++= Seq(
      "com.beachape" %%% "enumeratum" % enumeratumVersion,
      "org.typelevel" %%% "cats-core" % catsVersion
    ),
    moduleSettings,
    Test / scalacOptions ++= (if (tlIsScala3.value) Seq("-Yretain-trees") else Seq()),
    tlVersionIntroduced := Map("3" -> "3.1.0")
  )
  .nativeSettings(
    nativeSettings,
    tlVersionIntroduced := Map("2.13" -> "3.14.1", "3" -> "3.14.1")
  )

lazy val http4s = crossProject(JSPlatform, JVMPlatform, NativePlatform)
  .in(file("modules/http4s"))
  .dependsOn(core)
  .settings(
    name := "ciris-http4s",
    libraryDependencies ++= Seq(
      "com.comcast" %%% "ip4s-core" % ip4sVersion,
      "org.http4s" %%% "http4s-core" % http4sVersion,
      "org.typelevel" %%% "cats-core" % catsVersion
    ),
    moduleSettings
  )
  .jsSettings(Test / scalaJSLinkerConfig ~= (_.withModuleKind(ModuleKind.CommonJSModule)))
  .nativeSettings(nativeSettings)

lazy val http4sAws = crossProject(JSPlatform, JVMPlatform, NativePlatform)
  .in(file("modules/http4s-aws"))
  .dependsOn(http4s)
  .settings(
    name := "ciris-http4s-aws",
    libraryDependencies ++= Seq(
      "co.fs2" %%% "fs2-core" % fs2Version,
      "com.comcast" %%% "ip4s-core" % ip4sVersion,
      "com.magine" %%% "aws-regions" % awsRegionsVersion,
      "com.magine" %%% "http4s-aws" % http4sAwsVersion,
      "io.circe" %%% "circe-core" % circeVersion,
      "org.http4s" %%% "http4s-circe" % http4sVersion,
      "org.http4s" %%% "http4s-client" % http4sVersion,
      "org.http4s" %%% "http4s-core" % http4sVersion,
      "org.typelevel" %%% "case-insensitive" % caseInsensitiveVersion,
      "org.typelevel" %%% "cats-effect-kernel" % catsEffectVersion,
      "org.typelevel" %%% "cats-effect" % catsEffectVersion,
      "org.typelevel" %%% "cats-kernel" % catsVersion,
      "org.typelevel" %%% "vault" % vaultVersion,
      "org.typelevel" %%% "cats-core" % catsVersion
    ),
    moduleSettings,
    withoutScala212
  )
  .jvmSettings(tlVersionIntroduced := Map("2.13" -> "3.8.0", "3" -> "3.8.0"))
  .jsSettings(tlVersionIntroduced := Map("2.13" -> "3.10.0", "3" -> "3.10.0"))
  .nativeSettings(
    nativeSettings,
    tlVersionIntroduced := Map("2.13" -> "3.14.0", "3" -> "3.14.0")
  )

lazy val refined = crossProject(JSPlatform, JVMPlatform, NativePlatform)
  .in(file("modules/refined"))
  .dependsOn(core)
  .settings(
    name := "ciris-refined",
    libraryDependencies ++= Seq(
      "eu.timepit" %%% "refined" % refinedVersion,
      "org.typelevel" %%% "cats-core" % catsVersion
    ),
    moduleSettings
  )
  .nativeSettings(nativeSettings)

lazy val squants = crossProject(JSPlatform, JVMPlatform)
  .in(file("modules/squants"))
  .dependsOn(core)
  .settings(
    name := "ciris-squants",
    libraryDependencies ++= Seq(
      "org.typelevel" %%% "cats-core" % catsVersion,
      "org.typelevel" %%% "squants" % squantsVersion
    ),
    moduleSettings
  )

lazy val docs = project
  .in(file("site"))
  .enablePlugins(TypelevelSitePlugin)
  .dependsOn(
    core.jvm,
    circe.jvm,
    circeYaml,
    enumeratum.jvm,
    http4s.jvm,
    http4sAws.jvm,
    refined.jvm,
    squants.jvm
  )
  .settings {
    import laika.ast.Image
    import laika.ast.InlineSVGIcon
    import laika.ast.LengthUnit.em
    import laika.ast.LengthUnit.px
    import laika.ast.Path.Root
    import laika.ast.Styles
    import laika.config.ApiLinks
    import laika.config.LinkConfig
    import laika.helium.Helium
    import laika.helium.config.ButtonLink
    import laika.helium.config.ColorQuintet
    import laika.helium.config.Favicon
    import laika.helium.config.IconLink
    import laika.helium.config.LinkGroup
    import laika.helium.config.LinkPanel
    import laika.helium.config.ReleaseInfo
    import laika.helium.config.TextLink
    import laika.theme.config.Color
    import org.typelevel.sbt.site.GenericSiteSettings

    Seq(
      crossScalaVersions := Seq(scala3),
      scalacOptions ~= (_.filterNot(_.startsWith("-Wunused"))),
      scalacOptions += "-Yretain-trees",
      libraryDependencies ++= Seq(
        "eu.timepit" %%% "refined-cats" % refinedVersion,
        "org.http4s" %%% "http4s-ember-client" % http4sVersion,
        "org.typelevel" %%% "cats-effect" % catsEffectVersion
      ),
      Compile / packageDoc / mappings := (unidocs / Compile / packageDoc / mappings).value.map {
        case (file, path) => file -> path.replace('\\', '/')
      },
      laikaConfig ~= (_.withConfigValue(LinkConfig.empty.addApiLinks(ApiLinks("/api/")))),
      laikaIncludeAPI := true,
      tlSiteApiUrl := None,
      tlSitePreview := tlSitePreview.dependsOn(laikaGenerateAPI).value,
      mdocVariables ++= Map(
        "CATS_EFFECT_VERSION" -> catsEffectVersion,
        "CIRCE_CROSS_SCALA_VERSIONS" -> crossScalaVersionsOf(circe.jvm).value,
        "CIRCE_JS_CROSS_SCALA_VERSIONS" -> crossScalaVersionsOf(circe.js).value,
        "CIRCE_MODULE_NAME" -> (circe.jvm / moduleName).value,
        "CIRCE_NATIVE_CROSS_SCALA_VERSIONS" -> crossScalaVersionsOf(circe.native).value,
        "CIRCE_VERSION" -> circeVersion,
        "CIRCE_YAML_CROSS_SCALA_VERSIONS" -> crossScalaVersionsOf(circeYaml).value,
        "CIRCE_YAML_MODULE_NAME" -> (circeYaml / moduleName).value,
        "CIRCE_YAML_VERSION" -> circeYamlVersion,
        "CORE_CROSS_SCALA_VERSIONS" -> crossScalaVersionsOf(core.jvm).value,
        "CORE_JS_CROSS_SCALA_VERSIONS" -> crossScalaVersionsOf(core.js).value,
        "CORE_MODULE_NAME" -> (core.jvm / moduleName).value,
        "CORE_NATIVE_CROSS_SCALA_VERSIONS" -> crossScalaVersionsOf(core.native).value,
        "ENUMERATUM_CROSS_SCALA_VERSIONS" -> crossScalaVersionsOf(enumeratum.jvm).value,
        "ENUMERATUM_JS_CROSS_SCALA_VERSIONS" -> crossScalaVersionsOf(enumeratum.js).value,
        "ENUMERATUM_MODULE_NAME" -> (enumeratum.jvm / moduleName).value,
        "ENUMERATUM_NATIVE_CROSS_SCALA_VERSIONS" -> crossScalaVersionsOf(enumeratum.native).value,
        "ENUMERATUM_VERSION" -> enumeratumVersion,
        "HTTP4S_CROSS_SCALA_VERSIONS" -> crossScalaVersionsOf(http4s.jvm).value,
        "HTTP4S_JS_CROSS_SCALA_VERSIONS" -> crossScalaVersionsOf(http4s.js).value,
        "HTTP4S_MODULE_NAME" -> (http4s.jvm / moduleName).value,
        "HTTP4S_NATIVE_CROSS_SCALA_VERSIONS" -> crossScalaVersionsOf(http4s.native).value,
        "HTTP4S_VERSION" -> http4sVersion,
        "HTTP4SAWS_CROSS_SCALA_VERSIONS" -> crossScalaVersionsOf(http4sAws.jvm).value,
        "HTTP4SAWS_JS_CROSS_SCALA_VERSIONS" -> crossScalaVersionsOf(http4sAws.js).value,
        "HTTP4SAWS_MODULE_NAME" -> (http4sAws.jvm / moduleName).value,
        "HTTP4SAWS_NATIVE_CROSS_SCALA_VERSIONS" -> crossScalaVersionsOf(http4sAws.native).value,
        "HTTP4SAWS_VERSION" -> http4sAwsVersion,
        "MAJOR_VERSION" -> majorVersion(version.value),
        "ORGANIZATION" -> (ThisBuild / organization).value,
        "REFINED_CROSS_SCALA_VERSIONS" -> crossScalaVersionsOf(refined.jvm).value,
        "REFINED_JS_CROSS_SCALA_VERSIONS" -> crossScalaVersionsOf(refined.js).value,
        "REFINED_MODULE_NAME" -> (refined.jvm / moduleName).value,
        "REFINED_NATIVE_CROSS_SCALA_VERSIONS" -> crossScalaVersionsOf(refined.native).value,
        "REFINED_VERSION" -> refinedVersion,
        "SCALA_DOCS_VERSION" -> scalaVersionOf(scalaVersion.value),
        "SCALA_JS_MAJOR_MINOR_VERSION" -> scalaJsMajorMinorVersion,
        "SCALA_NATIVE_MAJOR_MINOR_VERSION" -> scalaNativeMajorMinorVersion,
        "SCALA_PUBLISH_VERSIONS" -> crossScalaVersionsOf(core.jvm).value,
        "SQUANTS_CROSS_SCALA_VERSIONS" -> crossScalaVersionsOf(squants.jvm).value,
        "SQUANTS_JS_CROSS_SCALA_VERSIONS" -> crossScalaVersionsOf(squants.js).value,
        "SQUANTS_MODULE_NAME" -> (squants.jvm / moduleName).value,
        "SQUANTS_VERSION" -> squantsVersion
      ),
      tlSiteHelium := {
        val gitHubUrl = "https://github.com/vlovgr/ciris"

        val apiIcon = InlineSVGIcon(
          """<svg class="svg-icon" width="100%" height="100%" viewBox="-2.234 0 16 16" version="1.1" xmlns="http://www.w3.org/2000/svg" aria-hidden="true">
            |  <!--
            |    Scaladoc logo from Scala 3 (https://github.com/scala/scala3)
            |    Copyright 2012-2026 EPFL
            |    Copyright 2012-2026 Lightbend, Inc. dba Akka
            |    Licensed under Apache 2.0 (https://www.apache.org/licenses/LICENSE-2.0)
            |    Changes: kept only the logo part, colored using theme variables
            |  -->
            |  <g class="svg-shape">
            |    <path d="M11.5308 4.90971V15.0071C11.5308 15.2704 11.4262 15.523 11.24 15.7092C11.0538 15.8954 10.8013 16 10.538 16H0.981693C0.796702 16.0013 0.615271 15.9491 0.4592 15.8498C0.318358 15.761 0.202352 15.6379 0.122042 15.492C0.0417313 15.3462 -0.000258878 15.1823 1.20084e-06 15.0158V0.992875C1.20084e-06 0.729552 0.104606 0.477014 0.290804 0.290816C0.477001 0.104618 0.729539 1.33479e-05 0.992863 1.33479e-05H6.63728C6.68899 -0.000456014 6.74005 0.0114593 6.78621 0.0347633L6.80358 0.0422095L6.82592 0.0546201C6.84079 0.0622531 6.85457 0.0718547 6.86688 0.0831653L11.4589 4.67515C11.4787 4.69916 11.495 4.72591 11.5073 4.75458C11.5261 4.80403 11.5341 4.85691 11.5308 4.90971Z"/>
            |    <path opacity="0.25" d="M2.31091 9.40619V10.3829C2.31091 10.5467 5.86412 10.8235 8.17872 11.3596C9.29569 11.1003 10.126 10.7801 10.126 10.3829V9.40619C10.126 9.0078 9.29693 8.68761 8.17872 8.42822C5.86412 8.96561 2.31091 9.24113 2.31091 9.40619Z"/>
            |    <path opacity="0.25" d="M2.31091 5.49797V6.4747C2.31091 6.63976 5.86412 6.91528 8.17872 7.45142C9.29569 7.19204 10.126 6.87308 10.126 6.4747V5.49797C10.126 5.09958 9.29693 4.77938 8.17872 4.52124C5.86412 5.05739 2.31091 5.3329 2.31091 5.49797Z"/>
            |    <path opacity="0.25" d="M2.31091 7.81014V10.7416C2.31091 10.4934 10.1297 10.0081 10.1297 8.78687V5.85669C10.1297 7.07791 2.31091 7.56565 2.31091 7.81014Z"/>
            |    <path opacity="0.25" d="M10.126 4.37235V4.87995C10.126 6.10117 2.30719 6.59015 2.30719 6.83216V3.8995C2.30719 3.72575 6.29973 3.42541 8.57711 2.82349L10.126 4.37235Z"/>
            |    <path opacity="0.25" d="M2.31091 11.7183V14.6498C2.31091 14.4016 10.1297 13.9163 10.1297 12.6951V9.76489C10.1297 10.9861 2.31091 11.4739 2.31091 11.7183Z"/>
            |    <path opacity="0.75" d="M1.86908 8.96306V9.94102C1.86908 10.1048 5.42228 10.3816 7.73689 10.9178C8.85386 10.6584 9.68414 10.3382 9.68414 9.94102V8.96306C9.68414 8.56591 8.8551 8.24571 7.73689 7.98633C5.42228 8.52371 1.86908 8.79923 1.86908 8.96306Z"/>
            |    <path opacity="0.75" d="M1.86908 5.05622V6.03294C1.86908 6.19677 5.42228 6.47353 7.73689 7.00967C8.85386 6.75029 9.68414 6.43009 9.68414 6.03294V5.05622C9.68414 4.65783 8.8551 4.33763 7.73689 4.07825C5.42228 4.61563 1.86908 4.89115 1.86908 5.05622Z"/>
            |    <path d="M1.86908 7.37446V10.3059C1.86908 10.0577 9.68786 9.5724 9.68786 8.35118V5.41479C9.68786 6.63601 1.86908 7.12376 1.86908 7.36825" style="fill: var(--component-area-bg)"/>
            |    <path d="M9.68414 3.93054V4.43814C9.68414 5.65936 1.86536 6.14834 1.86536 6.39035V3.46141C1.86536 3.28642 5.8579 2.98732 8.13528 2.38416L9.68414 3.93054Z" style="fill: var(--component-area-bg)"/>
            |    <path d="M1.86908 11.2765V14.2067C1.86908 13.9584 9.68786 13.4744 9.68786 12.2532V9.32178C9.68786 10.543 1.86908 11.032 1.86908 11.2765Z" style="fill: var(--component-area-bg)"/>
            |    <path d="M11.5309 4.9097V5.68538C11.5289 5.49046 11.4506 5.30408 11.3128 5.16624C11.175 5.02841 10.9886 4.95012 10.7937 4.94818H6.94631C6.89383 4.94496 6.84256 4.93108 6.79562 4.9074C6.74868 4.88371 6.70705 4.85071 6.67328 4.81042C6.63578 4.76439 6.6102 4.70983 6.59881 4.65156C6.59258 4.62513 6.58967 4.59804 6.59013 4.57089V0.744651C6.59013 0.54823 6.51253 0.35976 6.37422 0.220289C6.23591 0.080818 6.0481 0.00164237 5.85168 5.52132e-06H6.62736C6.67984 -0.000294065 6.73167 0.0116018 6.77877 0.0347555L6.79614 0.0422017L6.81848 0.0546123C6.83335 0.0622453 6.84713 0.0718469 6.85944 0.0831574L11.4514 4.67514C11.4713 4.69915 11.4876 4.7259 11.4998 4.75457C11.5212 4.80346 11.5317 4.85637 11.5309 4.9097Z"/>
            |  </g>
            |</svg>""".stripMargin,
          Some("API Documentation"),
          Styles("api")
        )

        val gitHubIcon = InlineSVGIcon(
          """<svg class="svg-icon" width="100%" height="100%" viewBox="0 0 16 16" version="1.1" xmlns="http://www.w3.org/2000/svg" aria-hidden="true">
            |  <!--
            |    Bootstrap Icons (https://icons.getbootstrap.com/)
            |    Copyright 2019-2024 The Bootstrap Authors
            |    Licensed under MIT (https://github.com/twbs/icons/blob/main/LICENSE)
            |  -->
            |  <g class="svg-shape">
            |    <path d="M8 0C3.58 0 0 3.58 0 8c0 3.54 2.29 6.53 5.47 7.59.4.07.55-.17.55-.38 0-.19-.01-.82-.01-1.49-2.01.37-2.53-.49-2.69-.94-.09-.23-.48-.94-.82-1.13-.28-.15-.68-.52-.01-.53.63-.01 1.08.58 1.23.82.72 1.21 1.87.87 2.33.66.07-.52.28-.87.51-1.07-1.78-.2-3.64-.89-3.64-3.95 0-.87.31-1.59.82-2.15-.08-.2-.36-1.02.08-2.12 0 0 .67-.21 2.2.82.64-.18 1.32-.27 2-.27s1.36.09 2 .27c1.53-1.04 2.2-.82 2.2-.82.44 1.1.16 1.92.08 2.12.51.56.82 1.27.82 2.15 0 3.07-1.87 3.75-3.65 3.95.29.25.54.73.54 1.48 0 1.07-.01 1.93-.01 2.2 0 .21.15.46.55.38A8.01 8.01 0 0 0 16 8c0-4.42-3.58-8-8-8"/>
            |  </g>
            |</svg>""".stripMargin,
          Some("GitHub"),
          Styles("github")
        )

        val discordIcon = InlineSVGIcon(
          """<svg class="svg-icon" width="100%" height="100%" viewBox="0 0 16 16" version="1.1" xmlns="http://www.w3.org/2000/svg" aria-hidden="true">
            |  <!--
            |    Bootstrap Icons (https://icons.getbootstrap.com/)
            |    Copyright 2019-2024 The Bootstrap Authors
            |    Licensed under MIT (https://github.com/twbs/icons/blob/main/LICENSE)
            |  -->
            |  <g class="svg-shape">
            |    <path d="M13.545 2.907a13.2 13.2 0 0 0-3.257-1.011.05.05 0 0 0-.052.025c-.141.25-.297.577-.406.833a12.2 12.2 0 0 0-3.658 0 8 8 0 0 0-.412-.833.05.05 0 0 0-.052-.025c-1.125.194-2.22.534-3.257 1.011a.04.04 0 0 0-.021.018C.356 6.024-.213 9.047.066 12.032q.003.022.021.037a13.3 13.3 0 0 0 3.995 2.02.05.05 0 0 0 .056-.019q.463-.63.818-1.329a.05.05 0 0 0-.01-.059l-.018-.011a9 9 0 0 1-1.248-.595.05.05 0 0 1-.02-.066l.015-.019q.127-.095.248-.195a.05.05 0 0 1 .051-.007c2.619 1.196 5.454 1.196 8.041 0a.05.05 0 0 1 .053.007q.121.1.248.195a.05.05 0 0 1-.004.085 8 8 0 0 1-1.249.594.05.05 0 0 0-.03.03.05.05 0 0 0 .003.041c.24.465.515.909.817 1.329a.05.05 0 0 0 .056.019 13.2 13.2 0 0 0 4.001-2.02.05.05 0 0 0 .021-.037c.334-3.451-.559-6.449-2.366-9.106a.03.03 0 0 0-.02-.019m-8.198 7.307c-.789 0-1.438-.724-1.438-1.612s.637-1.613 1.438-1.613c.807 0 1.45.73 1.438 1.613 0 .888-.637 1.612-1.438 1.612m5.316 0c-.788 0-1.438-.724-1.438-1.612s.637-1.613 1.438-1.613c.807 0 1.451.73 1.438 1.613 0 .888-.631 1.612-1.438 1.612"/>
            |  </g>
            |</svg>""".stripMargin,
          Some("Discord"),
          Styles("discord")
        )

        val projectLinks = List(
          IconLink.internal(Root / "api" / "ciris.html", apiIcon),
          IconLink.external(gitHubUrl, gitHubIcon),
          IconLink.external("https://discord.gg/eUTVJBYcpY", discordIcon)
        )

        Helium.defaults
          .extendWith(GenericSiteSettings.themeExtensions.value)
          .site
          .metadata(
            title = Some("Ciris · Functional Configurations for Scala"),
            description =
              Some("Functional, lightweight, and composable configuration loading for Scala."),
            authors = developers.value.map(_.name),
            language = Some("en"),
            version = Some(version.value)
          )
          .site
          .themeColors(
            primary = Color.hex("122932"),
            secondary = Color.hex("19647e"),
            primaryMedium = Color.hex("c5d3da"),
            primaryLight = Color.hex("f2f5f6"),
            text = Color.hex("24292e"),
            background = Color.hex("ffffff"),
            bgGradient = (Color.hex("122932"), Color.hex("153243"))
          )
          .site
          .syntaxHighlightingColors(
            base = ColorQuintet(
              Color.hex("f8f8f8"), // background
              Color.hex("717165"), // comments
              Color.hex("333333"), // punctuation
              Color.hex("333333"), // identifiers
              Color.hex("333333") // unclassified
            ),
            wheel = ColorQuintet(
              Color.hex("717171"), // substitutions, annotations
              Color.hex("333333"), // keywords, escape sequences
              Color.hex("990000"), // declaration names
              Color.hex("dd1144"), // literals
              Color.hex("445588") // types
            )
          )
          .site
          .clearFontResources
          .site
          .fontSizes(
            body = px(16),
            code = em(0.85),
            title = px(32),
            header2 = px(24),
            header3 = px(20),
            header4 = px(16),
            small = px(12)
          )
          .site
          .darkMode
          .disabled
          .site
          .layout(topBarHeight = px(50))
          .site
          .topNavigationBar(
            homeLink = IconLink.internal(
              Root / "README",
              InlineSVGIcon(
                IO.read(file("docs/img/logo.svg"))
                  .replaceFirst("<svg ", """<svg aria-hidden="true" """)
              ),
              text = Some("Ciris"),
              options = Styles("home-link")
            ),
            navLinks = projectLinks,
            highContrast = true
          )
          .site
          .internalCSS(Root / "css")
          .site
          .favIcons(
            Favicon.internal(Root / "img" / "logo.png", "180x180"),
            Favicon.internal(Root / "img" / "logo.svg")
          )
          .site
          .landingPage(
            logo = Some(
              Image.internal(Root / "img" / "logo.svg", height = Some(px(150)), alt = Some(""))
            ),
            title = Some("Ciris"),
            subtitle = Some("Functional Configurations for Scala"),
            latestReleases = tlLatestVersion.value.toList.map(ReleaseInfo("Latest Release", _)),
            license = Some("MIT"),
            titleLinks = Seq(
              ButtonLink.internal(Root / "overview.md", "Documentation"),
              LinkGroup.create(projectLinks.head, projectLinks.tail: _*)
            ),
            linkPanel = Some(
              LinkPanel(
                "Documentation",
                TextLink.internal(Root / "overview.md", "Overview"),
                TextLink.internal(Root / "quick-example.md", "Quick Example"),
                TextLink.internal(Root / "configurations.md", "Configurations"),
                TextLink.internal(Root / "integrations" / "circe.md", "Integrations")
              )
            ),
            projectLinks = Seq(TextLink.external(s"$gitHubUrl/releases", "Releases"))
          )
          .site
          .footer()
          .site
          .pageNavigation(sourceBaseURL = Some("https://github.com/vlovgr/ciris/tree/main/docs"))
      }
    )
  }

lazy val unidocs = project
  .enablePlugins(TypelevelUnidocPlugin)
  .settings(
    name := "ciris-docs",
    headerSettings,
    crossScalaVersions := Seq(scala3),
    ScalaUnidoc / unidoc / unidocProjectFilter := inProjects(
      core.jvm,
      circe.jvm,
      circeYaml,
      enumeratum.jvm,
      http4s.jvm,
      http4sAws.jvm,
      refined.jvm,
      squants.jvm
    ),
    ScalaUnidoc / unidoc / apiMappings := {
      val docsApiUrl = apiURL.value.map(_.toString)
      (ScalaUnidoc / unidoc / apiMappings).value.filterNot { case (_, url) =>
        docsApiUrl.contains(url.toString)
      }
    },
    ScalaUnidoc / unidoc / scalacOptions := {
      val docVersion = tlLatestVersion.value.getOrElse(version.value)
      val logo = (LocalRootProject / baseDirectory).value / "docs" / "img" / "logo.svg"
      val options = (ScalaUnidoc / unidoc / scalacOptions).value.filter {
        case "-Werror" | "-Wvalue-discard"                   => false
        case option if option.startsWith("-Ykind-projector") => false
        case _                                               => true
      }
      val projectOptions = withOption(options, "-project", "Ciris")
      withOption(projectOptions, "-project-version", s"v$docVersion") ++ Seq(
        "-comment-syntax:wiki",
        "-doc-canonical-base-url:https://cir.is/api/",
        "-groups",
        "-project-footer:Licensed under the MIT License.",
        s"-project-logo:${logo.getAbsolutePath}",
        "-social-links:github::https://github.com/vlovgr/ciris",
        "-social-links:discord::https://discord.gg/eUTVJBYcpY"
      )
    }
  )

lazy val headerSettings = Seq(
  headerLicense := Some(
    HeaderLicense.MIT(
      startYear.value.get.toString,
      "Viktor Rudebeck",
      HeaderLicenseStyle.SpdxSyntax
    )
  )
)

lazy val moduleSettings = headerSettings ++ Seq(
  libraryDependencies ++= Seq(
    "org.typelevel" %%% "cats-effect" % catsEffectVersion,
    "org.typelevel" %%% "cats-effect-laws" % catsEffectVersion,
    "org.typelevel" %%% "munit-cats-effect" % munitCatsEffectVersion,
    "org.typelevel" %%% "scalacheck-effect-munit" % scalaCheckEffectMunitVersion
  ).map(_ % Test)
)

lazy val nativeSettings = withoutScala212 ++ Seq(
  tlVersionIntroduced := Map("2.13" -> "3.13.0", "3" -> "3.13.0")
)

lazy val withoutScala212 = Seq(
  crossScalaVersions := Seq(scala213, scala3)
)

def majorVersion(version: String): String =
  version.split('.').head

def withOption(options: Seq[String], name: String, value: String): Seq[String] =
  options.indexOf(name) match {
    case -1    => options ++ Seq(name, value)
    case index => options.updated(index + 1, value)
  }

def scalaVersionOf(version: String): String = {
  if (version.contains("-")) version
  else {
    val (major, minor) =
      CrossVersion.partialVersion(version).get
    s"$major.$minor"
  }
}

def crossScalaVersionsOf(project: Project): Def.Initialize[String] =
  Def.setting {
    val scalaVersions = (project / crossScalaVersions).value.map(scalaVersionOf)
    if (scalaVersions.size <= 2) scalaVersions.mkString(" and ")
    else scalaVersions.init.mkString(", ") ++ " and " ++ scalaVersions.last
  }

lazy val scalaJsMajorMinorVersion =
  """"org.scala-js" % "sbt-scalajs" % "([^"]+)"""".r
    .findFirstMatchIn(IO.read(file("project/plugins.sbt")))
    .map(_.group(1))
    .flatMap(CrossVersion.partialVersion)
    .map { case (major, minor) => s"$major.$minor" }
    .getOrElse(throw new MessageOnlyException("Unable to determine Scala.js plugin version."))

lazy val scalaNativeMajorMinorVersion =
  """"org.scala-native" % "sbt-scala-native" % "([^"]+)"""".r
    .findFirstMatchIn(IO.read(file("project/plugins.sbt")))
    .map(_.group(1))
    .flatMap(CrossVersion.partialVersion)
    .map { case (major, minor) => s"$major.$minor" }
    .getOrElse(throw new MessageOnlyException("Unable to determine Scala Native plugin version."))
