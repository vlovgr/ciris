# Introduction

The introduction briefly covers how to define and load an example configuration.

1. We start by loading environment variables and system properties.
2. Then we decode values to specific types and handle secret values.
3. We combine values into larger configurations with error accumulation.
4. Next, we branch on values to load remaining configuration differently.
5. Finally, we take a look at loading and describing the configuration.

The introduction uses [ciris-enumeratum](integrations/enumeratum.md) and [iron-ciris](https://iltotore.github.io/iron/docs/modules/ciris.html) integrations.

## Loading Values

Configuration values are represented by @:api(ciris.ConfigValue). Using `env` we can describe an environment variable, and using `or` we can fall back to a system property with `prop`, if the environment variable is missing.

```scala mdoc:reset-object:silent
import ciris.*

val port: ConfigValue[Effect, String] =
  env("API_PORT").or(prop("api.port"))
```

A `ConfigValue` only describes how to load a value, so nothing has been loaded yet. The `Effect` type means the value can be loaded with any effect type, like `IO` from [Cats Effect](https://typelevel.org/cats-effect). Using `attempt`, we load the value and get either the value or a @:api(ciris.ConfigError), from which we take the error `messages`.

```scala mdoc
import cats.effect.IO
import cats.effect.unsafe.implicits.global
import cats.syntax.all.*

port.attempt[IO].unsafeRunSync().leftMap(_.messages.toList)
```

Neither `API_PORT` nor `api.port` is set here, so we get a message describing what is missing.

@:callout(info)
Note we only use `unsafeRunSync` here to show the result. In an application, we instead [load the configuration](#loading-the-configuration) as part of the program.
@:@

For more details on sources, see the page on [sources](features/sources.md).

## Decoding Values

Values are loaded as `String`s, and using `as` we can decode them to other types. Decoding uses a @:api(ciris.ConfigDecoder), which the library provides for common types like numbers and durations, while integration modules provide decoders for types from other libraries. Here, we use [iron-ciris](https://iltotore.github.io/iron/docs/modules/ciris.html) to decode the port as a `UserPortNumber`, which is a number between 1024 and 49151.

```scala mdoc:silent
import io.github.iltotore.iron.:|
import io.github.iltotore.iron.ciris.given
import io.github.iltotore.iron.constraint.numeric.Interval

type UserPortNumber = Int :| Interval.Closed[1024, 49151]

val apiPort: ConfigValue[Effect, Option[UserPortNumber]] =
  port.as[UserPortNumber].option
```

Using `option`, we get `None` if the port is missing, instead of an error. If the port is set but cannot be decoded, we still get an error. For more details, see the pages on [decoding](features/decoding.md) and [defaults](features/defaults.md).

The API key is required and should consist of 25 to 40 alphanumeric characters, which we describe with a refined type. Using `secret`, the key is wrapped in @:api(ciris.Secret), which keeps the key from being shown, including in error messages.

```scala mdoc:silent
import io.github.iltotore.iron.cats.given
import io.github.iltotore.iron.constraint.string.Match

type ApiKey = String :| Match["[a-zA-Z0-9]{25,40}"]

val apiKey: ConfigValue[Effect, Secret[ApiKey]] =
  env("API_KEY").as[ApiKey].secret
```

For more details on secrets, see the page on [secrets](features/secrets.md).

The application runs in different environments, which we define using [enumeratum](https://github.com/lloydmeta/enumeratum). With `CirisEnum` from [ciris-enumeratum](integrations/enumeratum.md), we can decode environments by their names, like `Production`.

```scala mdoc:silent
import enumeratum.{CirisEnum, Enum, EnumEntry}

sealed trait AppEnvironment extends EnumEntry

object AppEnvironment extends Enum[AppEnvironment] with CirisEnum[AppEnvironment] {
  case object Local extends AppEnvironment
  case object Testing extends AppEnvironment
  case object Production extends AppEnvironment

  val values = findValues
}

val appEnvironment: ConfigValue[Effect, AppEnvironment] =
  env("APP_ENV").as[AppEnvironment]
```

## Combining Values

Using `parMapN`, we can combine values into larger configurations. The values are then loaded in parallel, and errors are accumulated, so we get errors for all values which could not be loaded, rather than only for the first one.

```scala mdoc:silent
import io.github.iltotore.iron.constraint.any.Not
import io.github.iltotore.iron.constraint.collection.{Empty, MinLength}

type NonEmptyString = String :| Not[Empty]
type DatabasePassword = String :| MinLength[30]

final case class DatabaseConfig(
  username: NonEmptyString,
  password: Secret[DatabasePassword]
)

val databaseConfig: ConfigValue[Effect, DatabaseConfig] =
  (
    env("DATABASE_USERNAME").default("username").as[NonEmptyString],
    env("DATABASE_PASSWORD").as[DatabasePassword].secret
  ).parMapN(DatabaseConfig.apply)
```

Using `default`, we use `username` if `DATABASE_USERNAME` is missing. Since the default is specified before `as`, it is decoded like a loaded value.

The API configuration has a timeout which depends on the environment, so we define the configuration as a function of the environment. Using `default`, we create the timeout without loading anything, with no timeout when running locally or in testing.

```scala mdoc:silent
import scala.concurrent.duration.*
import AppEnvironment.{Local, Production, Testing}

final case class ApiConfig(
  port: Option[UserPortNumber],
  key: Secret[ApiKey],
  timeout: Option[FiniteDuration]
)

def apiConfig(environment: AppEnvironment): ConfigValue[Effect, ApiConfig] =
  (
    apiPort,
    apiKey,
    default(environment match {
      case Local | Testing => None
      case Production      => Some(10.seconds)
    })
  ).parMapN(ApiConfig.apply)
```

For more details on combining values, see the page on [combining](features/combining.md).

## Branching on Values

To load the API configuration, we first have to load the environment. Using `cases`, we load a value and continue with a configuration depending on the value. Since we list the possible values, the configuration for each value is known without loading anything, which we use to [describe the configuration](#describing-the-configuration).

```scala mdoc:silent
val api: ConfigValue[Effect, ApiConfig] =
  appEnvironment.cases(AppEnvironment.values)(apiConfig)
```

The values are loaded sequentially, so errors for the API configuration are only reported once the environment has been loaded. We could also use `flatMap`, but the configurations would then only be known after loading the environment. For more details on branching, see the page on [branching](features/branching.md).

## Loading the Configuration

Finally, we combine the configurations into a configuration for the application, again using `parMapN` to accumulate errors.

```scala mdoc:silent
final case class Config(
  name: NonEmptyString,
  api: ApiConfig,
  database: DatabaseConfig
)

val config: ConfigValue[Effect, Config] =
  (
    default("my-api").as[NonEmptyString],
    api,
    databaseConfig
  ).parMapN(Config.apply)
```

Using `load`, we load the configuration with an effect type, raising a @:api(ciris.ConfigException) if the configuration cannot be loaded. Following is an example of an application using `IO`.

```scala mdoc:silent
import cats.effect.IOApp

object Main extends IOApp.Simple {
  def run: IO[Unit] =
    config.load[IO].flatMap(IO.println)
}
```

Since neither the environment nor the database password is set here, we get errors for both of them. There is no error for the API key, since the API configuration is only loaded once the environment has been loaded.

```scala mdoc
config.attempt[IO].unsafeRunSync().leftMap(_.messages.toList)
```

For more details on loading, see the page on [loading](features/loading.md).

## Describing the Configuration

Since the configuration is known without loading it, we can describe it using `fields`. Using `renderMarkdown`, we get the following description.

```scala mdoc:silent
config.fields.renderMarkdown
```

```scala mdoc:passthrough
println(config.fields.renderMarkdown)
```

The description includes the type of each value, defaults, and whether values are required or secret. Values without keys, like the name and the timeout, are left out since there is nothing to configure. Using `complete`, we can check that the whole configuration is known, for example in a test.

```scala mdoc
config.fields.complete
```

For more details on describing configurations, see the page on [documentation](features/documentation.md).
