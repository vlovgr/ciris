# circe

The `@CIRCE_MODULE_NAME@` module provides @:api(ciris.ConfigDecoder)s for JSON using [circe](https://github.com/circe/circe).

## Getting Started

To get started with [sbt](https://scala-sbt.org), add the following line to your `build.sbt` file.

```scala
libraryDependencies += "@ORGANIZATION@" %% "@CIRCE_MODULE_NAME@" % "@VERSION@"
```

If you are using Scala.js or Scala Native, make sure to replace `%%` with `%%%` above.

## Usage

```scala mdoc
import ciris.*
import ciris.circe.*
import io.circe.{Decoder, Encoder}

case class SerialNumber(value: String)

object SerialNumber {
  given Decoder[SerialNumber] =
    Decoder[String].map(apply)

  given Encoder[SerialNumber] =
    Encoder[String].contramap(_.value)

  given ConfigCodec[String, SerialNumber] =
    circeConfigCodec("SerialNumber")
}

env("SERIAL").as[SerialNumber]
```

Using `circeConfigCodec`, defaults are described as JSON, for example in [documentation](../features/documentation.md). Without an `Encoder`, we can use `circeConfigDecoder` instead. For more details, see the page on [codecs](../features/decoding.md#codecs).
