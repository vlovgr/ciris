# Decoders

Values are loaded as `String`s, and using `as` we can attempt to decode them to other types. Decoding uses a @:api(ciris.ConfigDecoder), which the library provides for many common types, like numbers and durations. Integration modules provide decoders for types from other libraries, like [circe](../integrations/circe.md), [circe-yaml](../integrations/circe-yaml.md), [enumeratum](../integrations/enumeratum.md), [http4s](../integrations/http4s.md), [refined](../integrations/refined.md), and [squants](../integrations/squants.md).

```scala mdoc:silent
import ciris.*

val port: ConfigValue[Effect, Int] =
  env("API_PORT").or(prop("api.port")).as[Int]
```

For a brief introduction to decoding values, see the [introduction](../introduction.md#decoding-values).

## Custom Decoders

When decoding using `as`, a matching @:api(ciris.ConfigDecoder) instance has to be available. The library provides instances for many common types, but we can also write an instance.

```scala mdoc:silent
final case class PosInt private (value: Int)

object PosInt {
  def apply(value: Int): Option[PosInt] =
    if (value > 0)
      Some(new PosInt(value))
    else None

  given ConfigDecoder[String, PosInt] =
    ConfigDecoder[String, Int].mapOption("PosInt")(apply)
}

env("MAX_RETRIES").as[PosInt]
```

The type name given to `mapOption` is used in error messages, and as the type in [documentation](documentation.md).

## Codecs

When describing a configuration, for example in [documentation](documentation.md), defaults are shown as they would be configured. This requires a @:api(ciris.ConfigCodec), which is a decoder that can also encode values. The decoders provided by the library are codecs, and using `imap`, `imapEither`, and `imapOption` on a codec, we specify the inverse function used for encoding.

```scala mdoc:silent
final case class Port(value: Int)

object Port {
  given ConfigCodec[String, Port] =
    ConfigCodec[String, Int].imapOption("Port") { value =>
      if (value >= 0 && value <= 65535) Some(Port(value)) else None
    }(_.value)
}

val apiPort: ConfigValue[Effect, Port] =
  env("API_PORT").as[Port].default(Port(9000))
```

```scala mdoc:passthrough
println(apiPort.fields.renderMarkdown)
```

Since codecs are decoders, `as` works the same way. Using `withEncoder`, we can turn any decoder into a codec. For decoders that are not codecs, defaults are shown using `toString`, like `Port(9000)`.
