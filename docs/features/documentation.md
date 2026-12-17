# Documentation

Using `fields`, we get the @:api(ciris.ConfigFields) of a configuration, without loading it. With `renderMarkdown`, the fields are rendered as markdown tables.

For a brief introduction to describing configurations, see the [introduction](../introduction.md#describing-the-configuration).

## Rendering Markdown

Following is the configuration from [branching](branching.md#cases).

```scala mdoc:silent
import cats.syntax.all.*
import ciris.*
import scala.concurrent.duration.*

enum Environment {
  case Local, Production
}

given ConfigDecoder[String, Environment] =
  ConfigDecoder[String].collect("Environment") {
    case "local"      => Environment.Local
    case "production" => Environment.Production
  }

val apiPort: ConfigValue[Effect, Int] =
  env("APP_ENV").as[Environment].cases(Environment.values) {
    case Environment.Local      => default(9000)
    case Environment.Production => env("API_PORT").as[Int]
  }
```

We combine it with an API key and timeout, and render the fields as markdown.

```scala mdoc:silent
val described =
  (
    apiPort,
    env("API_KEY").or(prop("api.key")).secret,
    env("API_TIMEOUT").as[Duration].default(10.seconds)
  ).parTupled

described.fields.renderMarkdown
```

```scala mdoc:passthrough
println(described.fields.renderMarkdown)
```

Each field lists the keys in the order they are tried, the type, the default, and whether the value is required or secret. Types come from decoders, like the name given to `mapOption`, and from sources. Defaults of secrets are never shown.

Configurations from `cases`, `ifS`, and `select` are rendered as separate tables, with the conditions for when they are used. Branches without keys, like `default(9000)` above, are left out, since there is nothing to configure. Defaults for a combination of values get a footnote, since they are only used when all values are missing.

## Completeness

When using `flatMap`, the configuration is only partially known before loading. Using `complete`, we can check that all fields are known, for example in a test.

```scala mdoc
described.fields.complete
```
