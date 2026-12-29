# Overview

Ciris is a functional programming library for loading configurations.

In particular, the following features are supported.

- Loading values from multiple sources and defining default values.
- Composing multiple configuration values into larger configurations.
- Preventing secret values from being shown, redacting sensitive errors.
- Decoding configuration values to various commonly used types.
- Accumulating errors when multiple values cannot be loaded.

Documentation is kept up-to-date, currently documenting v@VERSION@ on Scala @SCALA_DOCS_VERSION@.

## Getting Started

To get started with [sbt](https://scala-sbt.org), add the following line to your `build.sbt` file.

```scala
libraryDependencies += "@ORGANIZATION@" %% "@CORE_MODULE_NAME@" % "@VERSION@"
```

Published for Scala @SCALA_PUBLISH_VERSIONS@, [Scala.js](https://www.scala-js.org) @SCALA_JS_MAJOR_MINOR_VERSION@ and [Scala Native](https://scala-native.org) @SCALA_NATIVE_MAJOR_MINOR_VERSION@.

For changes between versions, please refer to the [release notes](https://github.com/vlovgr/ciris/releases).

If you are using Scala.js or Scala Native, make sure to replace `%%` with `%%%` above.

For Scala 2.12, enable partial unification by adding the following line to `build.sbt`.

```scala
scalacOptions += "-Ypartial-unification"
```

### External Modules

Following is an incomplete list of third-party integrations.

- [`aws-regions-ciris`](https://vlovgr.github.io/aws-regions/integrations/ciris.html)
- [`ciris-aws-secretsmanager`](https://github.com/keirlawson/ciris-aws-secretsmanager)
- [`ciris-hocon`](https://github.com/2m/ciris-hocon)
- [`iron-ciris`](https://iltotore.github.io/iron/docs/modules/ciris.html)
- [`kinesis4cats-kcl-ciris`](https://etspaceman.github.io/kinesis4cats/kcl/ciris.html)
- [`kinesis4cats-kpl-ciris`](https://etspaceman.github.io/kinesis4cats/kpl/ciris.html)
- [`neotype-ciris`](https://github.com/kitlangton/neotype)
- [`secret-ciris`](https://github.com/geirolz/secret#ciris)

### Signatures

Stable release artifacts are signed with the [`3C73 EC3D A303 8ED3`](https://keys.openpgp.org/search?q=A130DFFBE3EB5850069A54173C73EC3DA3038ED3) key.

### Compatibility

Backwards binary-compatibility for the library is guaranteed between minor and patch versions.

Version `@MAJOR_VERSION@.a.b` is backwards binary-compatible with `@MAJOR_VERSION@.c.d` for any `a.b > c.d`.

Note binary-compatibility is not guaranteed between milestone releases.

### Snapshot Releases

To use the latest snapshot release, add the following lines to your `build.sbt` file.

```scala
resolvers += Resolver.sonatypeCentralSnapshots

libraryDependencies += "@ORGANIZATION@" %% "@CORE_MODULE_NAME@" % "@SNAPSHOT_VERSION@"
```

## Dependencies

Refer to the table below for dependencies and version support across modules.

| Module                                                   | Dependencies                                                                  | Scala                                   |
| -------------------------------------------------------- | ----------------------------------------------------------------------------- | --------------------------------------- |
| `@CORE_MODULE_NAME@`                                     | [cats-effect @CATS_EFFECT_VERSION@](https://github.com/typelevel/cats-effect) | Scala @CORE_CROSS_SCALA_VERSIONS@       |
| [`@CIRCE_MODULE_NAME@`](integrations/circe.md)           | [circe @CIRCE_VERSION@](https://github.com/circe/circe)                       | Scala @CIRCE_CROSS_SCALA_VERSIONS@      |
| [`@CIRCE_YAML_MODULE_NAME@`](integrations/circe-yaml.md) | [circe-yaml @CIRCE_YAML_VERSION@](https://github.com/circe/circe-yaml)        | Scala @CIRCE_YAML_CROSS_SCALA_VERSIONS@ |
| [`@ENUMERATUM_MODULE_NAME@`](integrations/enumeratum.md) | [enumeratum @ENUMERATUM_VERSION@](https://github.com/lloydmeta/enumeratum)    | Scala @ENUMERATUM_CROSS_SCALA_VERSIONS@ |
| [`@HTTP4S_MODULE_NAME@`](integrations/http4s.md)         | [http4s @HTTP4S_VERSION@](https://github.com/http4s/http4s)                   | Scala @HTTP4S_CROSS_SCALA_VERSIONS@     |
| [`@HTTP4SAWS_MODULE_NAME@`](integrations/http4s-aws.md)  | [http4s-aws @HTTP4SAWS_VERSION@](https://github.com/maginepro/http4s-aws)     | Scala @HTTP4SAWS_CROSS_SCALA_VERSIONS@  |
| [`@REFINED_MODULE_NAME@`](integrations/refined.md)       | [refined @REFINED_VERSION@](https://github.com/fthomas/refined)               | Scala @REFINED_CROSS_SCALA_VERSIONS@    |
| [`@SQUANTS_MODULE_NAME@`](integrations/squants.md)       | [squants @SQUANTS_VERSION@](https://github.com/typelevel/squants)             | Scala @SQUANTS_CROSS_SCALA_VERSIONS@    |

For Scala.js and Scala Native version support, refer to the following table.

| Module                     | Scala.js                                                                             | Scala Native                                                                                     |
| -------------------------- | ------------------------------------------------------------------------------------ | ------------------------------------------------------------------------------------------------ |
| `@CORE_MODULE_NAME@`       | Scala.js @SCALA_JS_MAJOR_MINOR_VERSION@ (Scala @CORE_JS_CROSS_SCALA_VERSIONS@)       | Scala Native @SCALA_NATIVE_MAJOR_MINOR_VERSION@ (Scala @CORE_NATIVE_CROSS_SCALA_VERSIONS@)       |
| `@CIRCE_MODULE_NAME@`      | Scala.js @SCALA_JS_MAJOR_MINOR_VERSION@ (Scala @CIRCE_JS_CROSS_SCALA_VERSIONS@)      | Scala Native @SCALA_NATIVE_MAJOR_MINOR_VERSION@ (Scala @CIRCE_NATIVE_CROSS_SCALA_VERSIONS@)      |
| `@CIRCE_YAML_MODULE_NAME@` | -                                                                                    | -                                                                                                |
| `@ENUMERATUM_MODULE_NAME@` | Scala.js @SCALA_JS_MAJOR_MINOR_VERSION@ (Scala @ENUMERATUM_JS_CROSS_SCALA_VERSIONS@) | Scala Native @SCALA_NATIVE_MAJOR_MINOR_VERSION@ (Scala @ENUMERATUM_NATIVE_CROSS_SCALA_VERSIONS@) |
| `@HTTP4S_MODULE_NAME@`     | Scala.js @SCALA_JS_MAJOR_MINOR_VERSION@ (Scala @HTTP4S_JS_CROSS_SCALA_VERSIONS@)     | Scala Native @SCALA_NATIVE_MAJOR_MINOR_VERSION@ (Scala @HTTP4S_NATIVE_CROSS_SCALA_VERSIONS@)     |
| `@HTTP4SAWS_MODULE_NAME@`  | Scala.js @SCALA_JS_MAJOR_MINOR_VERSION@ (Scala @HTTP4SAWS_JS_CROSS_SCALA_VERSIONS@)  | Scala Native @SCALA_NATIVE_MAJOR_MINOR_VERSION@ (Scala @HTTP4SAWS_NATIVE_CROSS_SCALA_VERSIONS@)  |
| `@REFINED_MODULE_NAME@`    | Scala.js @SCALA_JS_MAJOR_MINOR_VERSION@ (Scala @REFINED_JS_CROSS_SCALA_VERSIONS@)    | Scala Native @SCALA_NATIVE_MAJOR_MINOR_VERSION@ (Scala @REFINED_NATIVE_CROSS_SCALA_VERSIONS@)    |
| `@SQUANTS_MODULE_NAME@`    | Scala.js @SCALA_JS_MAJOR_MINOR_VERSION@ (Scala @SQUANTS_JS_CROSS_SCALA_VERSIONS@)    | -                                                                                                |

## Participation

Everyone is expected to follow the [Typelevel Code of Conduct](https://typelevel.org/code-of-conduct/) as described [here](https://github.com/vlovgr/ciris/blob/main/.github/CODE_OF_CONDUCT.md).

## License

Licensed under the [MIT license](https://opensource.org/licenses/MIT). Refer to the [license file](https://github.com/vlovgr/ciris/blob/main/license.txt).
