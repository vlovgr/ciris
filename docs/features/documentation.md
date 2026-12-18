# Documentation

Using `fields`, we get the @:api(ciris.ConfigFields) of a configuration, without loading it. With `renderMarkdown`, the fields are rendered as markdown tables, and they can also be rendered as [configuration files](#configuration-files).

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

Each field lists the keys in the order they are tried, the type, the default, and whether the value is required or secret. Types come from decoders, like the name given to `mapOption`, and from sources. Defaults, and values in conditions, are shown as they would be configured, using [codecs](decoding.md#codecs). Defaults of secrets are redacted.

Configurations from `cases`, `ifS`, `whenS`, and `select` are rendered as separate tables, with the conditions for when they are used. Branches without keys, like `default(9000)` above, are left out, since there is nothing to configure.

Defaults for a combination of values are shown in footnotes, since they are only used when all values are missing, or with `alt`, when any of them is missing. Using `parImapN`, the default is split into a default for each value, as explained for [defaults](defaults.md#compositions). When a value has its own default, it is listed before the split default.

## Descriptions

Using `describe`, we can add descriptions to fields. A description on a combination of values is used for fields without a description, so a description closer to a key takes precedence.

```scala mdoc:silent
val database =
  (
    env("DATABASE_URL").describe("JDBC URL, like `jdbc:postgresql://localhost/app`"),
    env("DATABASE_USERNAME"),
    env("DATABASE_PASSWORD").secret
  ).parTupled.describe("Credentials for the database")
```

```scala mdoc:passthrough
println(database.fields.renderMarkdown)
```

Descriptions are rendered as markdown, so they can contain code and links.

## Configuration Files

Using `renderEnvFile`, we render the environment variables as a `.env` file, with defaults as values. Following is the configuration from [rendering markdown](#rendering-markdown) as a `.env` file.

```scala mdoc:silent
described.fields.renderEnvFile
```

````scala mdoc:passthrough
println(s"```\n${described.fields.renderEnvFile}\n```")
````

Keys without a default which can be written, like required values and secrets, are commented out, so they can be filled in. Keys are also commented out when writing the default could change the configuration, for example when a key is read by more than one field. Descriptions and conditions are written as comments.

Using `renderConfigMap`, we instead render the environment variables as a Kubernetes `ConfigMap`.

````scala mdoc:passthrough
println(s"```yaml\n${described.fields.renderConfigMap("api")}\n```")
````

Using `renderProperties`, we render the system properties as a properties file.

````scala mdoc:passthrough
println(s"```\n${described.fields.renderProperties}\n```")
````

## Custom Renderers

Using `toList`, we get the fields as @:api(ciris.ConfigField)s, which we can render in other formats. Following is an example rendering the fields as a list.

```scala mdoc:silent
def renderKey(key: ConfigKey): String =
  key match {
    case ConfigKey.Named(prefix, name, suffix) =>
      List(prefix, s"`$name`", suffix).filter(_.nonEmpty).mkString(" ")
    case key =>
      key.description
  }

def renderList(fields: ConfigFields): String =
  fields.toList
    .map { field =>
      val keys = field.keys.map(renderKey).mkString(" or ").capitalize
      val required = if (field.optional) "" else " (required)"
      val when = field.conditions.map(condition => s" when ${condition.markdown}")
      s"- $keys$required${when.mkString}"
    }
    .mkString("\n")

renderList(described.fields)
```

```scala mdoc:passthrough
println(renderList(described.fields))
```

## Completeness

When using `flatMap`, the configuration is only partially known before loading. Using `complete`, we can check that all fields are known, for example in a test.

```scala mdoc
described.fields.complete
```
