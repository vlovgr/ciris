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
