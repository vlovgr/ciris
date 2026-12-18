# Defaults

Using `option` we wrap the value in `Option`, using `None` if the value is missing. Instead of using `None` as default with `option`, we can specify a default with `default`.

```scala mdoc:silent
import cats.syntax.all.*
import ciris.*
import scala.concurrent.duration.*

env("API_TIMEOUT").as[Duration].option

env("API_TIMEOUT").as[Duration].default(10.seconds)
```

Note that using `a.option` is equivalent to `a.map(_.some).default(None)`.

For a brief introduction to defaults, see the [introduction](../introduction.md#combining-values).

## Compositions

Default values will only be used if the value is missing. If the value is a composition of multiple values loaded in parallel, like with `parMapN`, the default will only be used if all of them are missing. Values loaded sequentially, like with `mapN`, stop loading at the first missing value, so the default is used if the first value is missing. Additionally, later defaults override any earlier defined defaults. This behaviour enables us to specify a default for a composition of values.

```scala mdoc:silent
final case class ApiConfig(port: Int, timeout: Option[Duration])

(
  env("API_PORT").as[Int],
  env("API_TIMEOUT").as[Duration].option
).parMapN(ApiConfig.apply).default {
  ApiConfig(3000, 20.seconds.some)
}
```

When describing the configuration, for example in [documentation](documentation.md), a default for a composition is shown as a whole, since it cannot be split. Using `parImapN` with the inverse function, the default is split into a default for each value.

```scala mdoc:silent
val apiConfig: ConfigValue[Effect, ApiConfig] =
  (
    env("API_PORT").as[Int],
    env("API_TIMEOUT").as[Duration].option
  ).parImapN(ApiConfig.apply)(config => (config.port, config.timeout)).default {
    ApiConfig(3000, 20.seconds.some)
  }
```

```scala mdoc:passthrough
println(apiConfig.fields.renderMarkdown)
```

## Fallbacks

When using a fallback with `or`, defaults in the fallback will override earlier defaults.

```scala mdoc:silent
env("API_PORT").as[Int].default(9000)
  .or(prop("api.port").as[Int].default(3000))
```

We can create a default value using `default`, with `a.default(b)` equivalent to `a.or(default(b))`.

```scala mdoc:silent
env("API_PORT").as[Int].or(default(9000))
```
