/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import cats.syntax.all._
import ciris.ConfigFieldsSpec.{ApiConfig, Port}
import munit.FunSuite
import scala.concurrent.duration._

final class ConfigFieldsSpec extends FunSuite {
  sealed abstract class Environment
  case object Local extends Environment
  case object Testing extends Environment
  case object Production extends Environment

  val environments: List[Environment] = List(Local, Testing, Production)

  implicit val environmentConfigDecoder: ConfigDecoder[String, Environment] =
    ConfigDecoder[String].mapOption("Environment")(s => environments.find(_.toString == s))

  def checkMarkdown[A](value: ConfigValue[Effect, A], expected: String): Unit =
    assertEquals(value.fields.renderMarkdown, expected.stripMargin)

  def typeNames[A](value: ConfigValue[Effect, A]): List[Option[String]] =
    value.fields.toList.map(_.typeName)

  test("alt") {
    checkMarkdown(
      env("API_PORT").alt(prop("api.port")).as[Int].default(9000),
      """|| Key                                                           | Type  | Default |
         || ------------------------------------------------------------- | ----- | ------- |
         || Environment variable `API_PORT` or system property `api.port` | `Int` | `9000`  |"""
    )
  }

  test("capitalization") {
    val flag = ConfigValue.missing[Boolean](ConfigKey("Feature flag"))
    val region =
      env("AWS_REGION").or(ConfigValue.missing[String](ConfigKey("AWS region from config")))

    checkMarkdown(
      flag.ifS(region, ConfigValue.default("none")),
      """|| Key          | Required |
         || ------------ | -------- |
         || Feature flag | Yes      |
         |
         |**When feature flag is `true`**
         |
         || Key                                                         | Type     | Required |
         || ----------------------------------------------------------- | -------- | -------- |
         || Environment variable `AWS_REGION` or AWS region from config | `String` | Yes      |"""
    )
  }

  test("cases") {
    val value =
      env("APP_ENV").as[Environment].cases(environments) {
        case Local | Testing => ConfigValue.default(9000)
        case Production      => env("API_PORT").as[Int]
      }

    checkMarkdown(
      value,
      """|| Key                            | Type          | Required |
         || ------------------------------ | ------------- | -------- |
         || Environment variable `APP_ENV` | `Environment` | Yes      |
         |
         |**When environment variable `APP_ENV` is `Production`**
         |
         || Key                             | Type  | Required |
         || ------------------------------- | ----- | -------- |
         || Environment variable `API_PORT` | `Int` | Yes      |"""
    )

    val conditions = value.fields.toList.map(_.conditions.map(c => (c.keys, c.values)))
    val expected = List(Nil, List((List(ConfigKey.env("APP_ENV")), List("Production"))))
    val descriptions = value.fields.toList.flatMap(_.conditions.map(_.description))
    assertEquals(conditions, expected)
    assertEquals(descriptions, List("environment variable APP_ENV is Production"))
    assert(value.fields.complete)
  }

  test("cases.identical") {
    checkMarkdown(
      env("APP_ENV").as[Environment].cases(environments)(_ => env("API_PORT").as[Int]),
      """|| Key                             | Type          | Required |
         || ------------------------------- | ------------- | -------- |
         || Environment variable `APP_ENV`  | `Environment` | Yes      |
         || Environment variable `API_PORT` | `Int`         | Yes      |"""
    )
  }

  test("cases.merged") {
    val value =
      env("APP_ENV").as[Environment].cases(environments) {
        case Local                => ConfigValue.default(9000)
        case Testing | Production => env("API_PORT").as[Int]
      }

    checkMarkdown(
      value,
      """|| Key                            | Type          | Required |
         || ------------------------------ | ------------- | -------- |
         || Environment variable `APP_ENV` | `Environment` | Yes      |
         |
         |**When environment variable `APP_ENV` is `Testing` or `Production`**
         |
         || Key                             | Type  | Required |
         || ------------------------------- | ----- | -------- |
         || Environment variable `API_PORT` | `Int` | Yes      |"""
    )
  }

  test("cases.encoded") {
    val lowercase =
      ConfigCodec[String].imapOption("Environment") { s =>
        environments.find(_.toString.toLowerCase == s)
      }(_.toString.toLowerCase)

    val value =
      env("APP_ENV").as(lowercase).cases(environments) {
        case Local | Testing => ConfigValue.default(9000)
        case Production      => env("API_PORT").as[Int]
      }

    checkMarkdown(
      value,
      """|| Key                            | Type          | Required |
         || ------------------------------ | ------------- | -------- |
         || Environment variable `APP_ENV` | `Environment` | Yes      |
         |
         |**When environment variable `APP_ENV` is `production`**
         |
         || Key                             | Type  | Required |
         || ------------------------------- | ----- | -------- |
         || Environment variable `API_PORT` | `Int` | Yes      |"""
    )
  }

  test("cases.unspecified") {
    assert(!env("APP_ENV").cases(Nil)(_ => env("API_PORT")).fields.complete)
  }

  test("default") {
    checkMarkdown(
      env("API_PORT").as[Int].default(9000),
      """|| Key                             | Type  | Default |
         || ------------------------------- | ----- | ------- |
         || Environment variable `API_PORT` | `Int` | `9000`  |"""
    )
  }

  test("default.backtick") {
    checkMarkdown(
      env("A").default("a`b"),
      """|| Key                      | Type     | Default   |
         || ------------------------ | -------- | --------- |
         || Environment variable `A` | `String` | `` a`b `` |"""
    )
  }

  test("default.empty") {
    checkMarkdown(
      env("A").default(""),
      """|| Key                      | Type     | Default |
         || ------------------------ | -------- | ------- |
         || Environment variable `A` | `String` | `""`    |"""
    )
  }

  test("default.escape") {
    checkMarkdown(
      env("A|B").default("x|y\nz"),
      """|| Key                         | Type     | Default   |
         || --------------------------- | -------- | --------- |
         || Environment variable `A\|B` | `String` | `x\|y\nz` |"""
    )
  }

  test("default.override") {
    val expected =
      """|| Key                      | Type     | Default |
         || ------------------------ | -------- | ------- |
         || Environment variable `A` | `String` | `y`     |"""

    checkMarkdown(env("A").default("x").default("y"), expected)
    checkMarkdown(env("A").or(ConfigValue.default("x")).default("y"), expected)
  }

  test("default.grouped") {
    val value =
      (env("API_PORT").as[Int], env("API_HOST")).parMapN((_, _)).default((9000, "localhost"))

    checkMarkdown(
      value,
      """|| Key                             | Type     | Default             |
         || ------------------------------- | -------- | ------------------- |
         || Environment variable `API_PORT` | `Int`    | `(9000,localhost)`¹ |
         || Environment variable `API_HOST` | `String` |                     |
         |
         |¹ Only when environment variable `API_PORT` and environment variable `API_HOST` are missing."""
    )
  }

  test("default.split") {
    val port = ConfigKey.env("API_PORT")
    val host = ConfigKey.env("API_HOST")
    val value = env("API_PORT").as[Int].product(env("API_HOST")).default((9000, "localhost"))

    checkMarkdown(
      value,
      """|| Key                             | Type     | Default      |
         || ------------------------------- | -------- | ------------ |
         || Environment variable `API_PORT` | `Int`    | `9000`¹      |
         || Environment variable `API_HOST` | `String` | `localhost`¹ |
         |
         |¹ Only when environment variable `API_PORT` and environment variable `API_HOST` are missing."""
    )

    val fields = value.fields.toList
    assertEquals(fields.map(_.defaultValue), List(Some("9000"), Some("localhost")))
    assertEquals(fields.map(_.defaultKeys), List(List(port, host), List(port, host)))
  }

  test("default.base64") {
    checkMarkdown(
      env("A").base64.default("hello"),
      """|| Key                      | Type     | Default    |
         || ------------------------ | -------- | ---------- |
         || Environment variable `A` | `Base64` | `aGVsbG8=` |"""
    )
  }

  test("default.encoded") {
    checkMarkdown(
      env("API_TIMEOUT").as[Duration].default(Duration.Inf),
      """|| Key                                | Type       | Default |
         || ---------------------------------- | ---------- | ------- |
         || Environment variable `API_TIMEOUT` | `Duration` | `Inf`   |"""
    )
  }

  test("default.encoded.missing") {
    val port = env("API_PORT").as[Int].as(ConfigDecoder[Int].map(Port(_))).default(Port(9000))

    checkMarkdown(
      port,
      """|| Key                             | Type  | Default      |
         || ------------------------------- | ----- | ------------ |
         || Environment variable `API_PORT` | `Int` | `Port(9000)` |"""
    )
  }

  test("default.imap") {
    checkMarkdown(
      env("API_PORT").as[Int].imap(Port(_))(_.value).default(Port(9000)),
      """|| Key                             | Type  | Default |
         || ------------------------------- | ----- | ------- |
         || Environment variable `API_PORT` | `Int` | `9000`  |"""
    )
  }

  test("default.parImapN") {
    val value =
      (env("API_PORT").as[Int], env("API_TIMEOUT").as[FiniteDuration])
        .parImapN(ApiConfig.apply)(config => (config.port, config.timeout))
        .default(ApiConfig(3000, 20.seconds))

    checkMarkdown(
      value,
      """|| Key                                | Type             | Default       |
         || ---------------------------------- | ---------------- | ------------- |
         || Environment variable `API_PORT`    | `Int`            | `3000`¹       |
         || Environment variable `API_TIMEOUT` | `FiniteDuration` | `20 seconds`¹ |
         |
         |¹ Only when environment variable `API_PORT` and environment variable `API_TIMEOUT` are missing."""
    )
  }

  test("default.parImapN.3") {
    val value =
      (env("A"), env("B").as[Int].option, env("C").secret)
        .parImapN((_, _, _))(identity)
        .default(("a", Some(1), Secret("c")))

    checkMarkdown(
      value,
      """|| Key                      | Type     | Default | Secret |
         || ------------------------ | -------- | ------- | ------ |
         || Environment variable `A` | `String` | `a`¹    |        |
         || Environment variable `B` | `Int`    | `1`¹    |        |
         || Environment variable `C` | `String` |         | Yes    |
         |
         |¹ Only when environment variable `A`, environment variable `B` and environment variable `C` are missing."""
    )
  }

  test("default.tupled") {
    val value = (env("A"), env("B"), env("C")).tupled.default(("a", "b", "c"))

    assertEquals(value.fields.toList.map(_.defaultValue), List(Some("a"), Some("b"), Some("c")))
  }

  test("describe") {
    checkMarkdown(
      env("API_PORT").as[Int].default(9000).describe("Port the API listens on"),
      """|| Key                             | Description             | Type  | Default |
         || ------------------------------- | ----------------------- | ----- | ------- |
         || Environment variable `API_PORT` | Port the API listens on | `Int` | `9000`  |"""
    )
  }

  test("describe.alternatives") {
    val first = env("A").describe("a").or(prop("b").describe("b"))
    val outer = env("A").or(prop("b")).describe("c")

    assertEquals(first.fields.toList.map(_.description), List(Some("a")))
    assertEquals(outer.fields.toList.map(_.description), List(Some("c")))
  }

  test("describe.composite") {
    val address =
      (env("API_HOST").describe("Host of the API"), env("API_PORT").as[Int]).parTupled
        .describe("Address of the API")

    val port =
      env("APP_ENV")
        .as[Environment]
        .cases(environments) {
          case Production => env("API_PORT").as[Int].describe("Port of the API")
          case _          => ConfigValue.default(9000)
        }
        .describe("Environment of the application")

    assertEquals(
      address.fields.toList.map(_.description),
      List(Some("Host of the API"), Some("Address of the API"))
    )
    assertEquals(
      port.fields.toList.map(_.description),
      List(Some("Environment of the application"), Some("Port of the API"))
    )
  }

  test("describe.markdown") {
    checkMarkdown(
      env("MODE").describe("Either `a|b`\nor `c`"),
      """|| Key                         | Description          | Type     | Required |
         || --------------------------- | -------------------- | -------- | -------- |
         || Environment variable `MODE` | Either `a\|b` or `c` | `String` | Yes      |"""
    )
  }

  test("duplicate") {
    checkMarkdown(
      (env("A"), env("A")).parMapN(_ ++ _),
      """|| Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `A` | `String` | Yes      |"""
    )
  }

  test("empty") {
    val fields = ConfigValue.default(1).fields
    assertEquals(fields.toList, Nil)
    assertEquals(fields.renderMarkdown, "")
    assert(fields.complete)
  }

  test("env") {
    checkMarkdown(
      env("API_KEY"),
      """|| Key                            | Type     | Required |
         || ------------------------------ | -------- | -------- |
         || Environment variable `API_KEY` | `String` | Yes      |"""
    )
  }

  test("flatMap") {
    val fields = env("APP_ENV").flatMap(_ => env("API_PORT")).fields
    assertEquals(fields.toList.map(_.keys), List(List(ConfigKey.env("APP_ENV"))))
    assert(!fields.complete)
  }

  test("ifS") {
    checkMarkdown(
      env("USE_TLS").as[Boolean].ifS(env("TLS_CERT"), ConfigValue.default("none")),
      """|| Key                            | Type      | Required |
         || ------------------------------ | --------- | -------- |
         || Environment variable `USE_TLS` | `Boolean` | Yes      |
         |
         |**When environment variable `USE_TLS` is `true`**
         |
         || Key                             | Type     | Required |
         || ------------------------------- | -------- | -------- |
         || Environment variable `TLS_CERT` | `String` | Yes      |"""
    )
  }

  test("key.escape") {
    val flag = ConfigValue.missing[Boolean](ConfigKey("key [a] *b* _c_ `d` \\e |f"))

    checkMarkdown(
      flag.ifS(prop("servers[0]"), ConfigValue.default("none")),
      """|| Key                                 | Required |
         || ----------------------------------- | -------- |
         || Key \[a\] \*b\* \_c\_ \`d\` \\e \|f | Yes      |
         |
         |**When key \[a\] \*b\* \_c\_ \`d\` \\e |f is `true`**
         |
         || Key                          | Type     | Required |
         || ---------------------------- | -------- | -------- |
         || System property `servers[0]` | `String` | Yes      |"""
    )
  }

  test("key.named") {
    checkMarkdown(
      ConfigValue.missing[String](ConfigKey.named("secret", "db_password", "in namespace *prod*")),
      """|| Key                                        | Required |
         || ------------------------------------------ | -------- |
         || Secret `db_password` in namespace \*prod\* | Yes      |"""
    )
  }

  test("option") {
    checkMarkdown(
      env("API_TIMEOUT").as[Int].option,
      """|| Key                                | Type  |
         || ---------------------------------- | ----- |
         || Environment variable `API_TIMEOUT` | `Int` |"""
    )
  }

  test("option.default") {
    checkMarkdown(
      env("API_TIMEOUT").as[Int].option.default(Some(20)),
      """|| Key                                | Type  | Default |
         || ---------------------------------- | ----- | ------- |
         || Environment variable `API_TIMEOUT` | `Int` | `20`    |"""
    )
  }

  test("option.default.imap") {
    checkMarkdown(
      env("API_PORT").as[Int].imap(Port(_))(_.value).option.default(Some(Port(9000))),
      """|| Key                             | Type  | Default |
         || ------------------------------- | ----- | ------- |
         || Environment variable `API_PORT` | `Int` | `9000`  |"""
    )
  }

  test("or") {
    checkMarkdown(
      env("API_PORT").or(prop("api.port")).as[Int].default(9000),
      """|| Key                                                           | Type  | Default |
         || ------------------------------------------------------------- | ----- | ------- |
         || Environment variable `API_PORT` or system property `api.port` | `Int` | `9000`  |"""
    )
  }

  test("or.composite") {
    checkMarkdown(
      (env("API_HOST"), env("API_PORT")).parMapN(_ ++ _).or(env("API_URL")),
      """|| Key                             | Type     | Required |
         || ------------------------------- | -------- | -------- |
         || Environment variable `API_HOST` | `String` | Yes      |
         || Environment variable `API_PORT` | `String` | Yes      |
         |
         |**When environment variable `API_HOST` and environment variable `API_PORT` are missing**
         |
         || Key                            | Type     | Required |
         || ------------------------------ | -------- | -------- |
         || Environment variable `API_URL` | `String` | Yes      |"""
    )
  }

  test("or.default") {
    val expected =
      """|| Key                                             | Type     | Default |
         || ----------------------------------------------- | -------- | ------- |
         || Environment variable `A` or system property `b` | `String` | `y`     |"""

    checkMarkdown(env("A").default("x").or(prop("b").default("y")), expected)
    checkMarkdown(env("A").or(prop("b")).default("y"), expected)
    checkMarkdown(env("A").or(prop("b")).or(ConfigValue.default("y")), expected)
  }

  test("parMapN") {
    val value =
      (
        env("API_PORT").as[Int].default(9000),
        env("API_KEY").secret,
        env("API_TIMEOUT").as[Int].option
      ).parTupled

    checkMarkdown(
      value,
      """|| Key                                | Type     | Default | Required | Secret |
         || ---------------------------------- | -------- | ------- | -------- | ------ |
         || Environment variable `API_PORT`    | `Int`    | `9000`  |          |        |
         || Environment variable `API_KEY`     | `String` |         | Yes      | Yes    |
         || Environment variable `API_TIMEOUT` | `Int`    |         |          |        |"""
    )
  }

  test("secret") {
    checkMarkdown(
      env("API_KEY").secret,
      """|| Key                            | Type     | Required | Secret |
         || ------------------------------ | -------- | -------- | ------ |
         || Environment variable `API_KEY` | `String` | Yes      | Yes    |"""
    )
  }

  test("secret.default") {
    val expected =
      """|| Key                            | Type     | Secret |
         || ------------------------------ | -------- | ------ |
         || Environment variable `API_KEY` | `String` | Yes    |"""

    checkMarkdown(env("API_KEY").secret.default(Secret("key")), expected)
    checkMarkdown(env("API_KEY").redacted.default("key"), expected)
    assertEquals(
      env("API_KEY").redacted.default("key").fields.toList.map(_.defaultValue),
      List(None)
    )
  }

  test("secret.default.decoder") {
    val value = env("API_KEY").as[Secret[String]].default(Secret("key"))
    assertEquals(value.fields.toList.map(_.defaultValue), List(Some(Secret("key").toString)))
  }

  test("secret.default.imap") {
    checkMarkdown(
      env("API_KEY").imap(_.trim)(_.trim).secret.default(Secret("key")),
      """|| Key                            | Type     | Secret |
         || ------------------------------ | -------- | ------ |
         || Environment variable `API_KEY` | `String` | Yes    |"""
    )
  }

  test("select") {
    val value =
      env("PORT").map(_.asLeft[Int]).select(env("OFFSET").map(_ => (_: String) => 1))

    checkMarkdown(
      value,
      """|| Key                         | Type     | Required |
         || --------------------------- | -------- | -------- |
         || Environment variable `PORT` | `String` | Yes      |
         |
         |**When selected by environment variable `PORT`**
         |
         || Key                           | Type     | Required |
         || ----------------------------- | -------- | -------- |
         || Environment variable `OFFSET` | `String` | Yes      |"""
    )
  }

  test("suspend") {
    val fields = ConfigValue.suspend(env("A")).fields
    assertEquals(fields.toList, Nil)
    assert(!fields.complete)
  }

  test("toString") {
    val value =
      (env("API_PORT").as[Int].default(9000).describe("Port"), env("API_KEY").secret).parTupled
    val expected =
      "ConfigFields(ConfigField(environment variable API_PORT, description = Port, type = Int, default = 9000), ConfigField(environment variable API_KEY, type = String, required, secret))"
    assertEquals(value.fields.toString, expected)
  }

  test("typeName.alternatives") {
    val timeout =
      env("TIMEOUT").as[FiniteDuration].or(env("TIMEOUT_SECONDS").as[Int].map(_.seconds))

    assertEquals(typeNames(env("A").as[Int].or(prop("b").as[Int])), List(Some("Int")))
    assertEquals(typeNames(timeout), List(Some("FiniteDuration or Int")))
    checkMarkdown(
      timeout,
      """|| Key                                                                      | Type                      | Required |
         || ------------------------------------------------------------------------ | ------------------------- | -------- |
         || Environment variable `TIMEOUT` or environment variable `TIMEOUT_SECONDS` | `FiniteDuration` or `Int` | Yes      |"""
    )
  }

  test("typeName.base64") {
    assertEquals(typeNames(env("A").base64), List(Some("Base64")))
  }

  test("typeName.imap") {
    assertEquals(typeNames(env("A").as[Int].imap(Port(_))(_.value)), List(Some("Int")))
    assertEquals(typeNames(env("A").imap(_.trim)(identity).as[Int]), List(Some("String")))
  }

  test("typeName.mapped") {
    assertEquals(typeNames(env("A").as[Int].map(_ + 1)), List(Some("Int")))
    assertEquals(typeNames(env("A").map(_.trim).as[Int]), List(Some("String")))
  }

  test("typeName.outermost") {
    val even = ConfigDecoder[Int].mapOption("Even")(Some(_).filter(_ % 2 == 0))
    val doubled = ConfigDecoder[Int].map(_ * 2)

    assertEquals(typeNames(env("A").as[Int].as(even)), List(Some("Even")))
    assertEquals(typeNames(env("A").as[Int].as(doubled)), List(Some("Int")))
  }

  test("typeName.source") {
    val key = ConfigKey("a")
    val typed = ConfigValue.source(key, "Port")(ConfigValue.missing[Int](key))
    val untyped = ConfigValue.source(key)(ConfigValue.missing[Int](key))

    assertEquals(typeNames(env("A")), List(Some("String")))
    assertEquals(typeNames(prop("a")), List(Some("String")))
    assertEquals(typeNames(typed), List(Some("Port")))
    assertEquals(typeNames(untyped), List(None))
    assertEquals(typeNames(ConfigValue.missing[String](key)), List(None))
  }

  test("typeName.simplified") {
    val typeName =
      s"eu.timepit.refined.api.Refined$$package.Refined[scala.Int, eu.timepit.refined.numeric.Greater[0]]"
    val value = env("A").as(ConfigDecoder[String].mapOption(typeName)(_ => None: Option[Int]))

    assertEquals(typeNames(value), List(Some(typeName)))
    checkMarkdown(
      value,
      """|| Key                      | Type                       | Required |
         || ------------------------ | -------------------------- | -------- |
         || Environment variable `A` | `Refined[Int, Greater[0]]` | Yes      |"""
    )
  }

  test("typeName.simplified.nested") {
    val typeName = "repl.MdocSession.MdocApp0.Environment"
    val value = env("A").as(ConfigDecoder[String].mapOption(typeName)(_ => None: Option[Int]))

    assertEquals(typeNames(value), List(Some(typeName)))
    checkMarkdown(
      value,
      """|| Key                      | Type          | Required |
         || ------------------------ | ------------- | -------- |
         || Environment variable `A` | `Environment` | Yes      |"""
    )
  }
}

object ConfigFieldsSpec {
  final case class Port(value: Int)

  final case class ApiConfig(port: Int, timeout: FiniteDuration)
}
