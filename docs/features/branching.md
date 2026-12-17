# Branching

Using `flatMap`, we can load different configurations depending on a value, but the configurations are then only known after loading the value. Using `cases`, `ifS`, `whenS`, and `select`, the configurations are instead known without loading, for example for [documentation](documentation.md).

For a brief introduction to branching, see the [introduction](../introduction.md#branching-on-values).

## Cases

Using `cases`, we list the possible values, and the configuration to use for each value.

```scala mdoc:silent
import ciris.*

enum Environment {
  case Local, Production
}

given ConfigCodec[String, Environment] =
  ConfigDecoder[String]
    .collect("Environment") {
      case "local"      => Environment.Local
      case "production" => Environment.Production
    }
    .withEncoder {
      case Environment.Local      => "local"
      case Environment.Production => "production"
    }

val apiPort: ConfigValue[Effect, Int] =
  env("APP_ENV").as[Environment].cases(Environment.values) {
    case Environment.Local      => default(9000)
    case Environment.Production => env("API_PORT").as[Int]
  }
```

Like `flatMap`, `cases` loads values sequentially, without error accumulation. Values which are not listed are still loaded, but are left out of the description. Since the instance is a codec, the values are described as they would be configured, as explained for [codecs](decoding.md#codecs).

## Conditions

For `Boolean` values, we can use `ifS`. For `Either` values, `select` only loads a function for `Left` values.

```scala mdoc:silent
env("USE_TLS").as[Boolean].ifS(env("TLS_PORT").as[Int], default(8080))
```

When only `true` values need a configuration, we can use `whenS`, which gives `None` for `false` values.

```scala mdoc:silent
env("USE_TLS").as[Boolean].whenS(env("TLS_PORT").as[Int])
```
