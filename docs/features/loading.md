# Loading

In order to load a configuration, we can use `load` and specify an effect type.

```scala mdoc:silent
import cats.effect.{ExitCode, IO, IOApp}
import ciris.*

val port: ConfigValue[Effect, Int] =
  env("API_PORT").or(prop("api.port")).as[Int]

object Main extends IOApp {
  def run(args: List[String]): IO[ExitCode] =
    port.load[IO].as(ExitCode.Success)
}
```

We can use `attempt` instead if we want access to the @:api(ciris.ConfigError) messages.

For a brief introduction to loading configurations, see the [introduction](../introduction.md#loading-the-configuration).

## Effect Types

The `Effect` type means the configuration value can be used with any effect type (with an `Async` instance). If we're working with a concrete effect type (e.g. `IO`) or an abstract effect type (i.e. `F[_]`), we can specify the return type explicitly or use `covary` in case we want to fix the effect type.

```scala mdoc
port: ConfigValue[IO, Int]

port.covary[IO]
```
