# circe-yaml

The `@CIRCE_YAML_MODULE_NAME@` module provides @:api(ciris.ConfigDecoder)s for YAML using [circe-yaml](https://github.com/circe/circe-yaml).

## Getting Started

To get started with [sbt](https://scala-sbt.org), add the following line to your `build.sbt` file.

```scala
libraryDependencies += "@ORGANIZATION@" %% "@CIRCE_YAML_MODULE_NAME@" % "@VERSION@"
```

## Usage

```scala mdoc
import ciris.*
import ciris.circe.yaml.*
import io.circe.{Decoder, Encoder}

case class SerialNumber(value: String)

object SerialNumber {
  given Decoder[SerialNumber] =
    Decoder[String].map(apply)

  given Encoder[SerialNumber] =
    Encoder[String].contramap(_.value)

  given ConfigCodec[String, SerialNumber] =
    circeYamlConfigCodec("SerialNumber")
}

env("SERIAL").as[SerialNumber]
```

Using `circeYamlConfigCodec`, defaults are described as JSON, which is also valid YAML, for example in [documentation](../features/documentation.md). Without an `Encoder`, we can use `circeYamlConfigDecoder` instead. For more details, see the page on [codecs](../features/decoding.md#codecs).
