# Sources

@:api(ciris.ConfigValue) is the central concept in the library. It represents a single configuration value or a composition of multiple values. The library provides functions like `env`, `file`, and `prop` for creating `ConfigValue`s for environment variables, file contents, and system properties. The [ciris-http4s-aws](../integrations/http4s-aws.md) module adds support for reading values from the [AWS Systems Manager (SSM) Parameter Store](https://docs.aws.amazon.com/systems-manager/latest/userguide/systems-manager-parameter-store.html), while [external modules](../overview.md#external-modules) provide support for additional configuration sources.

For a brief introduction to loading values, see the [introduction](../introduction.md#loading-values).

## Built-in Sources

Using `env`, `file`, and `prop`, we can describe environment variables, file contents, and system properties. Values are only loaded once we [load](loading.md) the configuration.

```scala mdoc:silent
import ciris.*
import java.nio.file.Paths

env("API_PORT")

file(Paths.get("/run/secrets/api-key"))

prop("api.port")
```

If a configuration value is missing, `or` lets us use a fallback. For more details, see [alternatives](combining.md#alternatives).

```scala mdoc:silent
env("API_PORT").or(prop("api.port"))
```

## Custom Sources

To support new configuration sources, we can use the @:api(ciris.ConfigValue$) functions. Following is an example showing how the `env` function can be defined.

```scala mdoc:silent
def env(name: String): ConfigValue[Effect, String] = {
  val key = ConfigKey.env(name)
  ConfigValue.source(key, "String") {
    ConfigValue.suspend {
      val value = System.getenv(name)

      if (value != null) {
        ConfigValue.loaded(key, value)
      } else {
        ConfigValue.missing(key)
      }
    }
  }
}
```

The @:api(ciris.ConfigKey) is a description of the key, e.g. `s"environment variable $name"`. The function returns `missing` when there is no value for the key, and `loaded` when a value is available. Since reading environment variables can throw `SecurityException`s, we capture side effects using `suspend`. Using `source`, the key and the type of the value are known without loading the value, which enables [documentation](documentation.md).
