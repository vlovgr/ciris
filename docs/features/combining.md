# Combining

Multiple configuration values can be combined into larger configurations. Using `parMapN`, values are loaded in parallel and errors are accumulated, while `flatMap` loads values sequentially. Using `or` and `alt`, we can combine alternative configurations.

For a brief introduction to combining values, see the [introduction](../introduction.md#combining-values).

## Parallel Loading

Multiple values can be loaded and combined in parallel, and errors accumulated, using `parMapN`.

```scala mdoc:silent
import cats.syntax.all.*
import ciris.*
import scala.concurrent.duration.*

final case class ApiConfig(port: Int, timeout: Option[Duration])

val port: ConfigValue[Effect, Int] =
  env("API_PORT").or(prop("api.port")).as[Int]

val timeout: ConfigValue[Effect, Option[Duration]] =
  env("API_TIMEOUT").as[Duration].option

val apiConfig: ConfigValue[Effect, ApiConfig] =
  (port, timeout).parMapN(ApiConfig.apply)
```

There is also a `Parallel` instance, so we can use functions like `parTraverse` to load values in parallel and accumulate errors.

```scala mdoc:silent
List("API_PORT", "ADMIN_PORT").parTraverse(name => env(name).as[Int])
```

## Sequential Loading

We can also use `flatMap`, or for-comprehensions, to load values without error accumulation.

```scala mdoc:silent
for {
  port <- env("API_PORT").or(prop("api.port")).as[Int]
  timeout <- env("API_TIMEOUT").as[Duration].option
} yield ApiConfig(port, timeout)
```

There is also a `Monad` instance, so we can use functions like `traverse` to load values sequentially. Its `pure` is `default`, which is also available as `ConfigValue.pure`.

```scala mdoc:silent
val ports: ConfigValue[Effect, List[Int]] =
  List("API_PORT", "ADMIN_PORT").traverse(name => env(name).as[Int])
```

When using `flatMap`, the configuration is only known after loading. For loading different configurations depending on a value, while still knowing the configurations without loading, see the page on [branching](branching.md).

## Alternatives

Using `or`, we can provide a fallback configuration. Similarly, `alt` allows us to provide an alternative configuration. The difference between them is that `alt` considers the alternative configuration even though the first configuration has been partially loaded (while `or` only considers the fallback configuration when the first configuration is missing).

Consider the following example where we have different configurations across environments.

```scala mdoc:silent
enum Config {
  case DevConfig(port: Int, admin: Boolean)
  case ProdConfig(port: Int, key: Secret[String])
}

val dev: ConfigValue[Effect, Config] = (
  env("API_PORT").as[Int],
  env("ADMIN").as[Boolean]
).parMapN(Config.DevConfig.apply)

val prod: ConfigValue[Effect, Config] = (
  env("API_PORT").as[Int],
  env("API_KEY").secret
).parMapN(Config.ProdConfig.apply)
```

If we set `API_PORT` and `API_KEY` and use `dev.or(prod)`, we will not attempt to load `prod`. This is because we succeeded to load `API_PORT` for `dev`, and will therefore not consider fallbacks. If we want to consider fallbacks even though a configuration was partially loaded, we can instead use `dev.alt(prod)`.
