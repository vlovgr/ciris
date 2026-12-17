# Secrets

When loading sensitive configuration values, `secret` can be used.

```scala mdoc:silent
import ciris.*

val apiKey: ConfigValue[Effect, Secret[String]] =
  env("API_KEY").secret
```

By using `secret`, the value is wrapped in @:api(ciris.Secret), which prevents the value from being shown. When shown, the value is replaced by the first 7 characters of the SHA-1 hash for the value. This enables us to check whether the correct secret is being used, while not exposing the value.

```scala mdoc
Secret("RacrqvWjuu4KVmnTG9b6xyZMTP7jnX")
```

To calculate the short hash ourselves, we can e.g. use `sha1sum`.

```bash
$ echo -n "RacrqvWjuu4KVmnTG9b6xyZMTP7jnX" | sha1sum | head -c 7
0a7425a
```

When using `secret`, sensitive details, like the value, are also redacted from errors.

For a brief introduction to secrets, see the [introduction](../introduction.md#decoding-values).

## Redacting

In addition to `secret` there is also `redacted` which redacts sensitive details from errors, without wrapping the value in @:api(ciris.Secret). We might not want to use @:api(ciris.Secret) and show the first 28/160 bits of the SHA-1 hash if there are few enough possible values to enable bruteforcing.
