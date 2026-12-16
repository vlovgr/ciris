/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import cats.syntax.all._
import munit.FunSuite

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

  test("alt") {
    checkMarkdown(
      env("API_PORT").alt(prop("api.port")).as[Int].default(9000),
      """|| Key                                                       | Default |
         || --------------------------------------------------------- | ------- |
         || Environment variable API_PORT or system property api.port | `9000`  |"""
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
         |**When feature flag is true**
         |
         || Key                                                       | Required |
         || --------------------------------------------------------- | -------- |
         || Environment variable AWS_REGION or AWS region from config | Yes      |"""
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
      """|| Key                          | Required |
         || ---------------------------- | -------- |
         || Environment variable APP_ENV | Yes      |
         |
         |**When environment variable APP_ENV is Production**
         |
         || Key                           | Required |
         || ----------------------------- | -------- |
         || Environment variable API_PORT | Yes      |"""
    )

    val conditions = value.fields.toList.map(_.conditions.map(c => (c.keys, c.values)))
    val expected = List(Nil, List((List(ConfigKey.env("APP_ENV")), List("Production"))))
    assertEquals(conditions, expected)
    assert(value.fields.complete)
  }

  test("cases.identical") {
    checkMarkdown(
      env("APP_ENV").as[Environment].cases(environments)(_ => env("API_PORT").as[Int]),
      """|| Key                           | Required |
         || ----------------------------- | -------- |
         || Environment variable APP_ENV  | Yes      |
         || Environment variable API_PORT | Yes      |"""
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
      """|| Key                          | Required |
         || ---------------------------- | -------- |
         || Environment variable APP_ENV | Yes      |
         |
         |**When environment variable APP_ENV is Testing or Production**
         |
         || Key                           | Required |
         || ----------------------------- | -------- |
         || Environment variable API_PORT | Yes      |"""
    )
  }

  test("cases.unspecified") {
    assert(!env("APP_ENV").cases(Nil)(_ => env("API_PORT")).fields.complete)
  }

  test("default") {
    checkMarkdown(
      env("API_PORT").as[Int].default(9000),
      """|| Key                           | Default |
         || ----------------------------- | ------- |
         || Environment variable API_PORT | `9000`  |"""
    )
  }

  test("default.backtick") {
    checkMarkdown(
      env("A").default("a`b"),
      """|| Key                    | Default   |
         || ---------------------- | --------- |
         || Environment variable A | `` a`b `` |"""
    )
  }

  test("default.empty") {
    checkMarkdown(
      env("A").default(""),
      """|| Key                    | Default |
         || ---------------------- | ------- |
         || Environment variable A | `""`    |"""
    )
  }

  test("default.escape") {
    checkMarkdown(
      env("A|B").default("x|y\nz"),
      """|| Key                       | Default   |
         || ------------------------- | --------- |
         || Environment variable A\|B | `x\|y\nz` |"""
    )
  }

  test("default.override") {
    val expected =
      """|| Key                    | Default |
         || ---------------------- | ------- |
         || Environment variable A | `y`     |"""

    checkMarkdown(env("A").default("x").default("y"), expected)
    checkMarkdown(env("A").or(ConfigValue.default("x")).default("y"), expected)
  }

  test("default.grouped") {
    val value =
      (env("API_PORT").as[Int], env("API_HOST")).parMapN((_, _)).default((9000, "localhost"))

    checkMarkdown(
      value,
      """|| Key                           | Default             |
         || ----------------------------- | ------------------- |
         || Environment variable API_PORT | `(9000,localhost)`¹ |
         || Environment variable API_HOST |                     |
         |
         |¹ Only when environment variable API_PORT and environment variable API_HOST are missing."""
    )
  }

  test("default.split") {
    val port = ConfigKey.env("API_PORT")
    val host = ConfigKey.env("API_HOST")
    val value = env("API_PORT").as[Int].product(env("API_HOST")).default((9000, "localhost"))

    checkMarkdown(
      value,
      """|| Key                           | Default      |
         || ----------------------------- | ------------ |
         || Environment variable API_PORT | `9000`¹      |
         || Environment variable API_HOST | `localhost`¹ |
         |
         |¹ Only when environment variable API_PORT and environment variable API_HOST are missing."""
    )

    val fields = value.fields.toList
    assertEquals(fields.map(_.defaultValue), List(Some("9000"), Some("localhost")))
    assertEquals(fields.map(_.defaultKeys), List(List(port, host), List(port, host)))
  }

  test("duplicate") {
    checkMarkdown(
      (env("A"), env("A")).parMapN(_ ++ _),
      """|| Key                    | Required |
         || ---------------------- | -------- |
         || Environment variable A | Yes      |"""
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
      """|| Key                          | Required |
         || ---------------------------- | -------- |
         || Environment variable API_KEY | Yes      |"""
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
      """|| Key                          | Required |
         || ---------------------------- | -------- |
         || Environment variable USE_TLS | Yes      |
         |
         |**When environment variable USE_TLS is true**
         |
         || Key                           | Required |
         || ----------------------------- | -------- |
         || Environment variable TLS_CERT | Yes      |"""
    )
  }

  test("option") {
    checkMarkdown(
      env("API_TIMEOUT").as[Int].option,
      """|| Key                              |
         || -------------------------------- |
         || Environment variable API_TIMEOUT |"""
    )
  }

  test("option.default") {
    checkMarkdown(
      env("API_TIMEOUT").as[Int].option.default(Some(20)),
      """|| Key                              | Default |
         || -------------------------------- | ------- |
         || Environment variable API_TIMEOUT | `20`    |"""
    )
  }

  test("or") {
    checkMarkdown(
      env("API_PORT").or(prop("api.port")).as[Int].default(9000),
      """|| Key                                                       | Default |
         || --------------------------------------------------------- | ------- |
         || Environment variable API_PORT or system property api.port | `9000`  |"""
    )
  }

  test("or.composite") {
    checkMarkdown(
      (env("API_HOST"), env("API_PORT")).parMapN(_ ++ _).or(env("API_URL")),
      """|| Key                           | Required |
         || ----------------------------- | -------- |
         || Environment variable API_HOST | Yes      |
         || Environment variable API_PORT | Yes      |
         |
         |**When environment variable API_HOST and environment variable API_PORT are missing**
         |
         || Key                          | Required |
         || ---------------------------- | -------- |
         || Environment variable API_URL | Yes      |"""
    )
  }

  test("or.default") {
    val expected =
      """|| Key                                         | Default |
         || ------------------------------------------- | ------- |
         || Environment variable A or system property b | `y`     |"""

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
      """|| Key                              | Default | Required | Secret |
         || -------------------------------- | ------- | -------- | ------ |
         || Environment variable API_PORT    | `9000`  |          |        |
         || Environment variable API_KEY     |         | Yes      | Yes    |
         || Environment variable API_TIMEOUT |         |          |        |"""
    )
  }

  test("secret") {
    checkMarkdown(
      env("API_KEY").secret,
      """|| Key                          | Required | Secret |
         || ---------------------------- | -------- | ------ |
         || Environment variable API_KEY | Yes      | Yes    |"""
    )
  }

  test("secret.default") {
    val expected =
      """|| Key                          | Secret |
         || ---------------------------- | ------ |
         || Environment variable API_KEY | Yes    |"""

    checkMarkdown(env("API_KEY").secret.default(Secret("key")), expected)
    checkMarkdown(env("API_KEY").redacted.default("key"), expected)
    assertEquals(
      env("API_KEY").redacted.default("key").fields.toList.map(_.defaultValue),
      List(None)
    )
  }

  test("select") {
    val value =
      env("PORT").map(_.asLeft[Int]).select(env("OFFSET").map(_ => (_: String) => 1))

    checkMarkdown(
      value,
      """|| Key                       | Required |
         || ------------------------- | -------- |
         || Environment variable PORT | Yes      |
         |
         |**When selected by environment variable PORT**
         |
         || Key                         | Required |
         || --------------------------- | -------- |
         || Environment variable OFFSET | Yes      |"""
    )
  }

  test("suspend") {
    val fields = ConfigValue.suspend(env("A")).fields
    assertEquals(fields.toList, Nil)
    assert(!fields.complete)
  }

  test("toString") {
    val value = (env("API_PORT").as[Int].default(9000), env("API_KEY").secret).parTupled
    val expected =
      "ConfigFields(ConfigField(environment variable API_PORT, default = 9000), ConfigField(environment variable API_KEY, required, secret))"
    assertEquals(value.fields.toString, expected)
  }
}
