/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import cats.syntax.all._
import scala.concurrent.duration._
import weaver.Expectations
import weaver.FunSuite

object ConfigFieldsSuite extends FunSuite {
  final case class Port(value: Int)

  final case class ApiConfig(port: Int, timeout: FiniteDuration)

  final case class Database(user: String, password: String)

  sealed abstract class Environment
  case object Local extends Environment
  case object Testing extends Environment
  case object Production extends Environment

  val environments: List[Environment] = List(Local, Testing, Production)

  implicit val environmentConfigDecoder: ConfigDecoder[String, Environment] =
    ConfigDecoder[String].mapOption("Environment")(s => environments.find(_.toString == s))

  def checkMarkdown[A](value: ConfigValue[Effect, A], expected: String): Expectations =
    expect.eql(expected.stripMargin, value.fields.renderMarkdown)

  def typeNames[A](value: ConfigValue[Effect, A]): List[Option[String]] =
    value.fields.toList.map(_.typeName)

  test("alt") {
    checkMarkdown(
      env("API_PORT").alt(prop("api.port")).as[Int].default(9000),
      """|| Key                                                           | Type  | Default | Required |
         || ------------------------------------------------------------- | ----- | ------- | -------- |
         || Environment variable `API_PORT` or system property `api.port` | `Int` | `9000`  | No       |"""
    )
  }

  test("alt.chain") {
    val value =
      (env("A").default("a"), env("B")).parTupled
        .alt((env("C"), env("D")).parTupled)
        .alt(env("E").map(e => (e, e)))

    checkMarkdown(
      value,
      """|| Key                      | Type     | Default | Required |
         || ------------------------ | -------- | ------- | -------- |
         || Environment variable `A` | `String` | `a`     | No       |
         || Environment variable `B` | `String` |         | No       |
         |
         |When environment variable `B` is missing:
         |
         || Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `C` | `String` | No       |
         || Environment variable `D` | `String` | No       |
         |
         |When environment variable `B` is missing, and either environment variable `C` or `D` is missing:
         |
         || Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `E` | `String` | Yes      |"""
    ) and
      checkMarkdown(
        env("A").alt(env("B")).alt((env("C"), env("D")).parMapN(_ + _)),
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No       |
           |
           |When environment variable `A` is missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `B` | `String` | No       |
           |
           |When environment variables `A` and `B` are missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `C` | `String` | Yes      |
           || Environment variable `D` | `String` | Yes      |"""
      )
  }

  test("alt.composite") {
    val value = (env("API_HOST"), env("API_PORT")).parMapN(_ ++ _).alt(env("API_URL"))

    val markdown =
      checkMarkdown(
        value,
        """|| Key                             | Type     | Required |
           || ------------------------------- | -------- | -------- |
           || Environment variable `API_HOST` | `String` | No       |
           || Environment variable `API_PORT` | `String` | No       |
           |
           |When either environment variable `API_HOST` or `API_PORT` is missing:
           |
           || Key                            | Type     | Required |
           || ------------------------------ | -------- | -------- |
           || Environment variable `API_URL` | `String` | Yes      |"""
      )

    val keys = List(ConfigKey.env("API_HOST"), ConfigKey.env("API_PORT"))
    val description = "either environment variable API_HOST or API_PORT is missing"
    val conditions = value.fields.toList.map(_.conditions.map(c => (c.keys, c.description)))
    markdown and expect.eql(List(Nil, Nil, List((keys, description))), conditions)
  }

  test("alt.composite.default") {
    val value = env("A").map(a => (a, a)).alt((env("B"), env("C")).parTupled).default(("x", "y"))

    val inner =
      env("A").alt((env("B"), env("C")).parMapN(_ + _).default("bc")).map(a => (a, a))

    val expected =
      """|| Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `A` | `String` | No¹      |
         |
         |¹ Defaults to `(x,y)` when environment variables `A`, `B` and `C` are missing.
         |
         |When environment variable `A` is missing:
         |
         || Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `B` | `String` | No¹      |
         || Environment variable `C` | `String` | No¹      |
         |
         |¹ Defaults to `(x,y)` when environment variables `A`, `B` and `C` are missing."""

    checkMarkdown(value, expected) and
      checkMarkdown(inner.default(("x", "y")), expected)
  }

  test("alt.composite.option") {
    checkMarkdown(
      env("A").alt((env("B"), env("C")).parMapN(_ + _).option.map(_.getOrElse(""))).default("x"),
      """|| Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `A` | `String` | No¹      |
         |
         |¹ Defaults to `x` when environment variables `A`, `B` and `C` are missing.
         |
         |When environment variable `A` is missing:
         |
         || Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `B` | `String` | No¹      |
         || Environment variable `C` | `String` | No¹      |
         |
         |¹ Defaults to `x` when environment variables `A`, `B` and `C` are missing."""
    )
  }

  test("alt.defaults") {
    val alternative = (env("C"), env("D")).parTupled
    val inner = (env("A").default("a"), env("B").default("b")).parTupled.alt(alternative)
    val outer = (env("A"), env("B")).parTupled.default(("a", "b")).alt(alternative)

    def conditions[A](value: ConfigValue[Effect, A]): List[List[String]] =
      value.fields.toList.map(_.conditions.map(_.description))

    val all = List("environment variables A and B are missing")
    val any = List("either environment variable A or B is missing")
    expect.eql(List(Nil, Nil, all, all), conditions(inner)) and
      expect.eql(List(Nil, Nil, any, any), conditions(outer)) and
      checkMarkdown(
        inner,
        """|| Key                      | Type     | Default | Required |
           || ------------------------ | -------- | ------- | -------- |
           || Environment variable `A` | `String` | `a`     | No       |
           || Environment variable `B` | `String` | `b`     | No       |
           |
           |When environment variables `A` and `B` are missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `C` | `String` | No       |
           || Environment variable `D` | `String` | No       |"""
      ) and
      checkMarkdown(
        outer,
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No¹      |
           || Environment variable `B` | `String` | No¹      |
           |
           |¹ Defaults to `(a,b)` when environment variables `A` and `B` are missing, and either environment variable `C` or `D` is missing.
           |
           |When either environment variable `A` or `B` is missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `C` | `String` | No¹      |
           || Environment variable `D` | `String` | No¹      |
           |
           |¹ Defaults to `(a,b)` when environment variables `A` and `B` are missing, and either environment variable `C` or `D` is missing."""
      ) and
      checkMarkdown(
        (env("A"), env("B")).parTupled.default(("a", "b")).alt(env("C").map(c => (c, c))),
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No¹      |
           || Environment variable `B` | `String` | No¹      |
           |
           |¹ Defaults to `(a,b)` when environment variables `A`, `B` and `C` are missing.
           |
           |When either environment variable `A` or `B` is missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `C` | `String` | No¹      |
           |
           |¹ Defaults to `(a,b)` when environment variables `A`, `B` and `C` are missing."""
      ) and
      checkMarkdown(
        env("A").default("a").alt((env("B"), env("C")).parMapN(_ + _)),
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No¹      |
           |
           |¹ Defaults to `a` when environment variable `A` is missing, and either environment variable `B` or `C` is missing.
           |
           |When environment variable `A` is missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `B` | `String` | No¹      |
           || Environment variable `C` | `String` | No¹      |
           |
           |¹ Defaults to `a` when environment variable `A` is missing, and either environment variable `B` or `C` is missing."""
      )
  }

  test("alt.nested") {
    val value =
      (env("A").or(prop("a")), env("B")).parTupled.alt((env("C"), env("D")).parTupled)

    val missing =
      List(
        "either environment variable A and system property a are missing, or environment variable B is missing"
      )

    val inner = (env("A").default("a"), env("B")).parMapN(_ + _).alt(env("C"))

    expect.eql(
      List(Nil, Nil, missing, missing),
      value.fields.toList.map(_.conditions.map(_.description))
    ) and
      checkMarkdown(
        (inner, env("D").default("d")).parMapN(_ + _).alt(env("E")),
        """|| Key                      | Type     | Default | Required |
           || ------------------------ | -------- | ------- | -------- |
           || Environment variable `A` | `String` | `a`     | No       |
           || Environment variable `B` | `String` |         | No       |
           || Environment variable `D` | `String` | `d`     | No       |
           |
           |When environment variable `B` is missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `C` | `String` | No       |
           |
           |When environment variables `B` and `C` are missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `E` | `String` | Yes      |"""
      )
  }

  test("alt.or") {
    val value = (env("A"), env("B")).parMapN(_ + _).or(env("C")).alt(env("D"))
    val nested = env("A").or(env("B").alt((env("C"), env("D")).parMapN(_ + _))).alt(env("E"))

    val missing =
      List(
        "either exactly one of environment variables A and B is missing, or environment variables A, B and C are missing"
      )

    expect.eql(
      List(Nil, Nil, List("environment variables A and B are missing"), missing),
      value.fields.toList.map(_.conditions.map(_.description))
    ) and
      checkMarkdown(
        value,
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No       |
           || Environment variable `B` | `String` | No       |
           |
           |When environment variables `A` and `B` are missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `C` | `String` | No       |
           |
           |When either exactly one of environment variables `A` and `B` is missing, or environment variables `A`, `B` and `C` are missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `D` | `String` | Yes      |"""
      ) and
      checkMarkdown(
        env("A").or((env("B"), env("C")).parMapN(_ + _)).alt(env("D")),
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No       |
           |
           |When environment variable `A` is missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `B` | `String` | No       |
           || Environment variable `C` | `String` | No       |
           |
           |When environment variable `A` is missing, and either environment variable `B` or `C` is missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `D` | `String` | Yes      |"""
      ) and
      checkMarkdown(
        nested,
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No       |
           |
           |When environment variable `A` is missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `B` | `String` | No       |
           |
           |When environment variables `A` and `B` are missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `C` | `String` | No       |
           || Environment variable `D` | `String` | No       |
           |
           |When environment variables `A` and `B` are missing, and either environment variable `C` or `D` is missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `E` | `String` | Yes      |"""
      ) and
      expect.eql(
        """|# A=
           |
           |# When environment variable A is missing:
           |# B=
           |
           |# When environment variables A and B are missing:
           |# C=
           |# D=
           |
           |# When environment variables A and B are missing, and either environment variable C or D is missing:
           |# E=""".stripMargin,
        nested.fields.renderEnvFile
      )
  }

  test("alt.or.defaults") {
    val alternative = (env("A"), env("B")).parMapN(_ + _).default("ab").or(env("C"))

    checkMarkdown(
      alternative.alt(env("D")),
      """|| Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `A` | `String` | No¹      |
         || Environment variable `B` | `String` | No¹      |
         |
         |¹ Defaults to `ab` when environment variables `A`, `B`, `C` and `D` are missing.
         |
         |When environment variables `A` and `B` are missing:
         |
         || Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `C` | `String` | No¹      |
         |
         |¹ Defaults to `ab` when environment variables `A`, `B`, `C` and `D` are missing.
         |
         |When either exactly one of environment variables `A` and `B` is missing, or environment variables `A`, `B` and `C` are missing:
         |
         || Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `D` | `String` | No¹      |
         |
         |¹ Defaults to `ab` when environment variables `A`, `B`, `C` and `D` are missing."""
    ) and
      checkMarkdown(
        alternative.alt(env("D").default("d")),
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No       |
           || Environment variable `B` | `String` | No       |
           |
           |When environment variables `A` and `B` are missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `C` | `String` | No       |
           |
           |When either exactly one of environment variables `A` and `B` is missing, or environment variables `A`, `B` and `C` are missing:
           |
           || Key                      | Type     | Default | Required |
           || ------------------------ | -------- | ------- | -------- |
           || Environment variable `D` | `String` | `d`     | No       |"""
      ) and
      checkMarkdown(
        (env("A"), env("B")).mapN(_ + _).or(ConfigValue.default("ab")).alt(env("C")),
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No¹      |
           || Environment variable `B` | `String` | No¹      |
           |
           |¹ Defaults to `ab` when environment variables `A` and `C` are missing.
           |
           |When either environment variable `A` or `B` is missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `C` | `String` | No¹      |
           |
           |¹ Defaults to `ab` when environment variables `A` and `C` are missing."""
      ) and
      checkMarkdown(
        env("A").or(env("B").default("b")).alt((env("C"), env("D")).parMapN(_ + _)),
        """|| Key                             | Type     | Required |
           || ------------------------------- | -------- | -------- |
           || Environment variable `A` or `B` | `String` | No¹      |
           |
           |¹ Defaults to `b` when environment variables `A` and `B` are missing, and either environment variable `C` or `D` is missing.
           |
           |When environment variables `A` and `B` are missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `C` | `String` | No¹      |
           || Environment variable `D` | `String` | No¹      |
           |
           |¹ Defaults to `b` when environment variables `A` and `B` are missing, and either environment variable `C` or `D` is missing."""
      )
  }

  test("alt.or.partial") {
    def conditions[A](value: ConfigValue[Effect, A]): List[String] =
      value.fields.toList.last.conditions.map(_.description)

    val optional = (env("A"), env("B").option).parMapN(_ + _.orEmpty).or(env("C")).alt(env("D"))
    val three = (env("A"), env("B"), env("C")).parMapN(_ + _ + _).or(env("D")).alt(env("E"))
    val before = env("X").or((env("A"), env("B")).parMapN(_ + _)).or(env("C")).alt(env("D"))
    val two = (env("A"), env("B")).parMapN(_ + _).or((env("C"), env("D")).parMapN(_ + _))
    val nested =
      (env("A"), env("B")).parMapN(_ + _).or((env("C").or(prop("c")), env("D")).parMapN(_ + _))

    checkMarkdown(
      (env("A"), env("B")).mapN(_ + _).or(env("C")).alt(env("D")),
      """|| Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `A` | `String` | No       |
         || Environment variable `B` | `String` | No       |
         |
         |When environment variable `A` is missing:
         |
         || Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `C` | `String` | No       |
         |
         |When either environment variable `A` or `B` is missing, and environment variable `C` is missing if environment variable `A` is missing:
         |
         || Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `D` | `String` | Yes      |"""
    ) and
      expect.eql(
        List(
          "environment variable A is missing",
          "environment variable C is missing if environment variables A and B are missing"
        ),
        conditions(optional)
      ) and
      expect.eql(
        List(
          "either some but not all of environment variables A, B and C are missing, or environment variables A, B, C and D are missing"
        ),
        conditions(three)
      ) and
      expect.eql(
        List(
          "environment variable X is missing",
          "either exactly one of environment variables A and B is missing, or environment variables A, B and C are missing"
        ),
        conditions(before)
      ) and
      expect.eql(
        List(
          "either environment variable A or B is missing",
          "either environment variable C or D is missing if environment variables A and B are missing",
          "environment variable E is missing if environment variables A, B, C and D are missing"
        ),
        conditions(two.or(env("E")).alt(env("F")))
      ) and
      expect.eql(
        List(
          "either environment variable A or B is missing",
          "either environment variable C and system property c are missing, or environment variable D is missing, if environment variables A and B are missing"
        ),
        conditions(nested.alt(env("E")))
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
         |When feature flag is `true`:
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

    val markdown =
      checkMarkdown(
        value,
        """|| Key                            | Type          | Required |
           || ------------------------------ | ------------- | -------- |
           || Environment variable `APP_ENV` | `Environment` | Yes      |
           |
           |When environment variable `APP_ENV` is `Production`:
           |
           || Key                             | Type  | Required |
           || ------------------------------- | ----- | -------- |
           || Environment variable `API_PORT` | `Int` | Yes      |"""
      )

    val conditions = value.fields.toList.map(_.conditions.map(c => (c.keys, c.values)))
    val expected = List(Nil, List((List(ConfigKey.env("APP_ENV")), List("Production"))))
    val descriptions = value.fields.toList.flatMap(_.conditions.map(_.description))
    markdown and
      expect.eql(expected, conditions) and
      expect.eql(List("environment variable APP_ENV is Production"), descriptions) and
      expect(value.fields.complete)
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
         |When environment variable `APP_ENV` is `Testing` or `Production`:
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
         |When environment variable `APP_ENV` is `production`:
         |
         || Key                             | Type  | Required |
         || ------------------------------- | ----- | -------- |
         || Environment variable `API_PORT` | `Int` | Yes      |"""
    )
  }

  test("cases.option") {
    val options = None :: environments.map(Some(_))

    checkMarkdown(
      env("APP_ENV").as[Environment].option.cases(options) {
        case None             => env("DEFAULT_PORT").as[Int]
        case Some(Production) => env("API_PORT").as[Int]
        case Some(_)          => ConfigValue.default(9000)
      },
      """|| Key                            | Type          | Required |
         || ------------------------------ | ------------- | -------- |
         || Environment variable `APP_ENV` | `Environment` | No       |
         |
         |When environment variable `APP_ENV` is missing:
         |
         || Key                                 | Type  | Required |
         || ----------------------------------- | ----- | -------- |
         || Environment variable `DEFAULT_PORT` | `Int` | Yes      |
         |
         |When environment variable `APP_ENV` is `Production`:
         |
         || Key                             | Type  | Required |
         || ------------------------------- | ----- | -------- |
         || Environment variable `API_PORT` | `Int` | Yes      |"""
    ) and
      checkMarkdown(
        env("APP_ENV").as[Environment].option.cases(options) {
          case None | Some(Local) => env("LOCAL_PORT").as[Int]
          case Some(_)            => env("API_PORT").as[Int]
        },
        """|| Key                            | Type          | Required |
           || ------------------------------ | ------------- | -------- |
           || Environment variable `APP_ENV` | `Environment` | No       |
           |
           |When environment variable `APP_ENV` is missing or `Local`:
           |
           || Key                               | Type  | Required |
           || --------------------------------- | ----- | -------- |
           || Environment variable `LOCAL_PORT` | `Int` | Yes      |
           |
           |When environment variable `APP_ENV` is `Testing` or `Production`:
           |
           || Key                             | Type  | Required |
           || ------------------------------- | ----- | -------- |
           || Environment variable `API_PORT` | `Int` | Yes      |"""
      ) and
      checkMarkdown(
        env("APP_ENV").as[Environment].option.cases(options) {
          case Some(Production) => env("API_PORT").as[Int]
          case _                => env("LOCAL_PORT").as[Int]
        },
        """|| Key                            | Type          | Required |
           || ------------------------------ | ------------- | -------- |
           || Environment variable `APP_ENV` | `Environment` | No       |
           |
           |When environment variable `APP_ENV` is missing, `Local` or `Testing`:
           |
           || Key                               | Type  | Required |
           || --------------------------------- | ----- | -------- |
           || Environment variable `LOCAL_PORT` | `Int` | Yes      |
           |
           |When environment variable `APP_ENV` is `Production`:
           |
           || Key                             | Type  | Required |
           || ------------------------------- | ----- | -------- |
           || Environment variable `API_PORT` | `Int` | Yes      |"""
      )
  }

  test("cases.or") {
    checkMarkdown(
      env("APP_ENV").or(prop("app.env")).as[Environment].cases(environments) {
        case Local | Testing => ConfigValue.default(9000)
        case Production      => env("API_PORT").as[Int]
      },
      """|| Key                                                         | Type          | Required |
         || ----------------------------------------------------------- | ------------- | -------- |
         || Environment variable `APP_ENV` or system property `app.env` | `Environment` | Yes      |
         |
         |When the value of environment variable `APP_ENV` or system property `app.env` is `Production`:
         |
         || Key                             | Type  | Required |
         || ------------------------------- | ----- | -------- |
         || Environment variable `API_PORT` | `Int` | Yes      |"""
    )
  }

  test("cases.nested") {
    checkMarkdown(
      env("A").or(env("APP_ENV").as[Environment].cases(environments) {
        case Production => env("B").alt((env("C"), env("D")).parMapN(_ + _))
        case _          => ConfigValue.default("x")
      }),
      """|| Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `A` | `String` | No       |
         |
         |When environment variable `A` is missing:
         |
         || Key                            | Type          | Required |
         || ------------------------------ | ------------- | -------- |
         || Environment variable `APP_ENV` | `Environment` | Yes      |
         |
         |When environment variable `A` is missing, and environment variable `APP_ENV` is `Production`:
         |
         || Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `B` | `String` | No       |
         |
         |When environment variable `A` is missing, environment variable `APP_ENV` is `Production`, and environment variable `B` is missing:
         |
         || Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `C` | `String` | Yes      |
         || Environment variable `D` | `String` | Yes      |"""
    )
  }

  test("cases.unspecified") {
    expect(!env("APP_ENV").cases(Nil)(_ => env("API_PORT")).fields.complete)
  }

  test("cases.default") {
    val port =
      env("APP_ENV").as[Environment].cases(environments) {
        case Local | Testing => ConfigValue.default(9000)
        case Production      => env("API_PORT").as[Int]
      }

    val defaulted =
      env("APP_ENV").as[Environment].default(Local).cases(environments) {
        case Local | Testing => env("API_PORT").as[Int]
        case Production      => env("API_PORT").as[Int]
      }

    val identical =
      env("APP_ENV").as[Environment].cases(environments)(_ => env("API_PORT").as[Int])

    checkMarkdown(
      port.default(3000),
      """|| Key                            | Type          | Required |
         || ------------------------------ | ------------- | -------- |
         || Environment variable `APP_ENV` | `Environment` | No¹      |
         |
         |¹ Defaults to `3000` when environment variable `APP_ENV` is missing.
         |
         |When environment variable `APP_ENV` is `Production`:
         |
         || Key                             | Type  | Required |
         || ------------------------------- | ----- | -------- |
         || Environment variable `API_PORT` | `Int` | Yes      |"""
    ) and
      checkMarkdown(
        defaulted.default(3000),
        """|| Key                             | Type          | Default | Required |
           || ------------------------------- | ------------- | ------- | -------- |
           || Environment variable `APP_ENV`  | `Environment` | `Local` | No¹      |
           || Environment variable `API_PORT` | `Int`         |         | No¹      |
           |
           |¹ Defaults to `3000` when environment variables `APP_ENV` and `API_PORT` are missing."""
      ) and
      checkMarkdown(
        identical.default(3000),
        """|| Key                             | Type          | Required |
           || ------------------------------- | ------------- | -------- |
           || Environment variable `APP_ENV`  | `Environment` | No¹      |
           || Environment variable `API_PORT` | `Int`         | No¹      |
           |
           |¹ Defaults to `3000` when environment variable `APP_ENV` is missing."""
      ) and
      checkMarkdown(
        port.or(prop("api.port").as[Int]),
        """|| Key                            | Type          | Required |
           || ------------------------------ | ------------- | -------- |
           || Environment variable `APP_ENV` | `Environment` | No       |
           |
           |When environment variable `APP_ENV` is `Production`:
           |
           || Key                             | Type  | Required |
           || ------------------------------- | ----- | -------- |
           || Environment variable `API_PORT` | `Int` | Yes      |
           |
           |When environment variable `APP_ENV` is missing:
           |
           || Key                        | Type  | Required |
           || -------------------------- | ----- | -------- |
           || System property `api.port` | `Int` | Yes      |"""
      )
  }

  test("default") {
    checkMarkdown(
      env("API_PORT").as[Int].default(9000),
      """|| Key                             | Type  | Default | Required |
         || ------------------------------- | ----- | ------- | -------- |
         || Environment variable `API_PORT` | `Int` | `9000`  | No       |"""
    )
  }

  test("default.alt") {
    val default = ConfigValue.default(("a", "b"))
    val first = (env("A"), env("B")).parTupled
    val second = (env("C"), env("D")).parTupled

    val single =
      checkMarkdown(
        env("A").alt(prop("b")).alt(ConfigValue.default("x")),
        """|| Key                                             | Type     | Default | Required |
           || ----------------------------------------------- | -------- | ------- | -------- |
           || Environment variable `A` or system property `b` | `String` | `x`     | No       |"""
      )

    val combined =
      checkMarkdown(
        first.alt(default),
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No¹      |
           || Environment variable `B` | `String` | No¹      |
           |
           |¹ Defaults to `(a,b)` when either environment variable `A` or `B` is missing."""
      )

    val outer =
      checkMarkdown(
        first.alt(default).default(("x", "y")),
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No¹      |
           || Environment variable `B` | `String` | No¹      |
           |
           |¹ Defaults to `(x,y)` when either environment variable `A` or `B` is missing."""
      )

    val split =
      checkMarkdown(
        (env("A"), env("B")).parImapN((_, _))(identity).alt(default),
        """|| Key                      | Type     | Default | Required |
           || ------------------------ | -------- | ------- | -------- |
           || Environment variable `A` | `String` | `a`¹    | No       |
           || Environment variable `B` | `String` | `b`¹    | No       |
           |
           |¹ Only when either environment variable `A` or `B` is missing."""
      )

    val mapped =
      checkMarkdown(
        (env("A"), env("B"))
          .parImapN((_, _))(identity)
          .alt(default)
          .map(identity)
          .default(("x", "y")),
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No¹      |
           || Environment variable `B` | `String` | No¹      |
           |
           |¹ Defaults to `(x,y)` when either environment variable `A` or `B` is missing."""
      )

    val chain =
      checkMarkdown(
        first.alt(second).alt(default),
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No¹      |
           || Environment variable `B` | `String` | No¹      |
           |
           |¹ Defaults to `(a,b)` when either environment variable `A` or `B` is missing, and either environment variable `C` or `D` is missing.
           |
           |When either environment variable `A` or `B` is missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `C` | `String` | No¹      |
           || Environment variable `D` | `String` | No¹      |
           |
           |¹ Defaults to `(a,b)` when either environment variable `A` or `B` is missing, and either environment variable `C` or `D` is missing."""
      )

    single and combined and outer and split and mapped and chain
  }

  test("default.alt.redacted") {
    val default = ConfigValue.default("x").redacted
    val first = (env("A"), env("B")).parMapN(_ + _)
    val second = (env("C"), env("D")).parMapN(_ + _)

    val single =
      checkMarkdown(
        env("A").or(default),
        """|| Key                      | Type     | Default  | Required |
           || ------------------------ | -------- | -------- | -------- |
           || Environment variable `A` | `String` | Redacted | No       |"""
      )

    val combined =
      checkMarkdown(
        default.alt(first),
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No¹      |
           || Environment variable `B` | `String` | No¹      |
           |
           |¹ Defaults to a redacted value when either environment variable `A` or `B` is missing."""
      )

    val earlier =
      checkMarkdown(
        first.or(default).alt(second),
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No¹      |
           || Environment variable `B` | `String` | No¹      |
           |
           |¹ Defaults to a redacted value when environment variables `A` and `B` are missing, and either environment variable `C` or `D` is missing.
           |
           |When either environment variable `A` or `B` is missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `C` | `String` | No¹      |
           || Environment variable `D` | `String` | No¹      |
           |
           |¹ Defaults to a redacted value when environment variables `A` and `B` are missing, and either environment variable `C` or `D` is missing."""
      )

    val values =
      List(env("A").or(default), default.alt(first), first.or(default).alt(second))
        .flatMap(_.fields.toList.flatMap(_.defaults.flatMap(_.value)))

    single and combined and earlier and expect.eql(Nil, values)
  }

  test("default.backtick") {
    checkMarkdown(
      env("A").default("a`b"),
      """|| Key                      | Type     | Default   | Required |
         || ------------------------ | -------- | --------- | -------- |
         || Environment variable `A` | `String` | `` a`b `` | No       |"""
    ) and
      checkMarkdown(
        env("A").default("a``b"),
        """|| Key                      | Type     | Default      | Required |
           || ------------------------ | -------- | ------------ | -------- |
           || Environment variable `A` | `String` | ``` a``b ``` | No       |"""
      )
  }

  test("default.empty") {
    checkMarkdown(
      env("A").default(""),
      """|| Key                      | Type     | Default | Required |
         || ------------------------ | -------- | ------- | -------- |
         || Environment variable `A` | `String` | `""`    | No       |"""
    )
  }

  test("default.escape") {
    checkMarkdown(
      env("A|B").default("x|y\nz"),
      """|| Key                         | Type     | Default   | Required |
         || --------------------------- | -------- | --------- | -------- |
         || Environment variable `A\|B` | `String` | `x\|y\nz` | No       |"""
    )
  }

  test("default.spaces") {
    checkMarkdown(
      env("A").default(" a "),
      """|| Key                      | Type     | Default | Required |
         || ------------------------ | -------- | ------- | -------- |
         || Environment variable `A` | `String` | `  a  ` | No       |"""
    )
  }

  test("default.override") {
    val expected =
      """|| Key                      | Type     | Default | Required |
         || ------------------------ | -------- | ------- | -------- |
         || Environment variable `A` | `String` | `y`     | No       |"""

    checkMarkdown(env("A").default("x").default("y"), expected) and
      checkMarkdown(env("A").or(ConfigValue.default("x")).default("y"), expected)
  }

  test("default.grouped") {
    val value =
      (env("API_PORT").as[Int], env("API_HOST")).parMapN((_, _)).default((9000, "localhost"))

    checkMarkdown(
      value,
      """|| Key                             | Type     | Required |
         || ------------------------------- | -------- | -------- |
         || Environment variable `API_PORT` | `Int`    | No¹      |
         || Environment variable `API_HOST` | `String` | No¹      |
         |
         |¹ Defaults to `(9000,localhost)` when environment variables `API_PORT` and `API_HOST` are missing."""
    )
  }

  test("default.grouped.inner") {
    val a = ConfigKey.env("A")
    val b = ConfigKey.env("B")
    val first = (env("A").default("x"), env("B")).parMapN(_ + _).default("y")
    val all = (env("A").default("x"), env("B").default("z")).parMapN(_ + _).default("y")

    checkMarkdown(
      first,
      """|| Key                      | Type     | Default | Required |
         || ------------------------ | -------- | ------- | -------- |
         || Environment variable `A` | `String` | `x`     | No¹      |
         || Environment variable `B` | `String` |         | No¹      |
         |
         |¹ Defaults to `y` when environment variables `A` and `B` are missing."""
    ) and
      checkMarkdown(
        all,
        """|| Key                      | Type     | Default | Required |
           || ------------------------ | -------- | ------- | -------- |
           || Environment variable `A` | `String` | `x`     | No¹      |
           || Environment variable `B` | `String` | `z`     | No¹      |
           |
           |¹ Defaults to `y` when environment variables `A` and `B` are missing."""
      ) and
      expect.eql(
        List(
          List((Option("x"), List(a)), (Option("y"), List(a, b))),
          List((Option.empty[String], List(a, b)))
        ),
        first.fields.toList.map(_.defaults.map(default => (default.value, default.keys)))
      )
  }

  test("default.grouped.alt") {
    checkMarkdown(
      (env("A").alt((env("B"), env("C")).parMapN(_ + _)), env("D")).parMapN(_ + _).default("x"),
      """|| Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `A` | `String` | No¹      |
         || Environment variable `D` | `String` | No¹      |
         |
         |¹ Defaults to `x` when environment variables `A`, `B`, `C` and `D` are missing.
         |
         |When environment variable `A` is missing:
         |
         || Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `B` | `String` | No¹      |
         || Environment variable `C` | `String` | No¹      |
         |
         |¹ Defaults to `x` when environment variables `A`, `B`, `C` and `D` are missing."""
    )
  }

  test("default.sequential") {
    val mapped = (env("A"), env("B")).mapN((_, _)).default(("x", "y"))
    val traversed = List("A", "B").traverse(env).default(List("x", "y"))
    val tupled = (env("A"), env("B")).tupled.default(("x", "y"))
    val defaulted = (env("A").default("a"), env("B")).mapN((_, _)).default(("x", "y"))

    checkMarkdown(
      mapped,
      """|| Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `A` | `String` | No¹      |
         || Environment variable `B` | `String` | No¹      |
         |
         |¹ Defaults to `(x,y)` when environment variable `A` is missing."""
    ) and
      checkMarkdown(
        traversed,
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No¹      |
           || Environment variable `B` | `String` | No¹      |
           |
           |¹ Defaults to `List(x, y)` when environment variable `A` is missing."""
      ) and
      checkMarkdown(
        tupled,
        """|| Key                      | Type     | Default | Required |
           || ------------------------ | -------- | ------- | -------- |
           || Environment variable `A` | `String` | `x`     | No       |
           || Environment variable `B` | `String` | `y`¹    | No¹      |
           |
           |¹ Only when environment variable `A` is missing."""
      ) and
      checkMarkdown(
        defaulted,
        """|| Key                      | Type     | Default | Required |
           || ------------------------ | -------- | ------- | -------- |
           || Environment variable `A` | `String` | `a`     | No¹      |
           || Environment variable `B` | `String` |         | No¹      |
           |
           |¹ Defaults to `(x,y)` when environment variables `A` and `B` are missing."""
      )
  }

  test("default.split") {
    val port = ConfigKey.env("API_PORT")
    val value = env("API_PORT").as[Int].product(env("API_HOST")).default((9000, "localhost"))

    val markdown =
      checkMarkdown(
        value,
        """|| Key                             | Type     | Default      | Required |
           || ------------------------------- | -------- | ------------ | -------- |
           || Environment variable `API_PORT` | `Int`    | `9000`       | No       |
           || Environment variable `API_HOST` | `String` | `localhost`¹ | No¹      |
           |
           |¹ Only when environment variable `API_PORT` is missing."""
      )

    val fields = value.fields.toList
    markdown and
      expect.eql(List(List("9000"), List("localhost")), fields.map(_.defaults.flatMap(_.value))) and
      expect.eql(List(List(List(port)), List(List(port))), fields.map(_.defaults.map(_.keys)))
  }

  test("default.split.combined") {
    checkMarkdown(
      ((env("A"), env("B")).parTupled, (env("C"), env("D")).parTupled)
        .parImapN((_, _))(identity)
        .default((("a", "b"), ("c", "d"))),
      """|| Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `A` | `String` | No¹      |
         || Environment variable `B` | `String` | No¹      |
         || Environment variable `C` | `String` | No²      |
         || Environment variable `D` | `String` | No²      |
         |
         |¹ Defaults to `(a,b)` when environment variables `A`, `B`, `C` and `D` are missing.
         |
         |² Defaults to `(c,d)` when environment variables `A`, `B`, `C` and `D` are missing."""
    )
  }

  test("default.split.inner") {
    val value =
      (env("A").default("x"), env("B")).parImapN((_, _))(identity).default(("y1", "y2"))

    val nested =
      ((env("A").default("w"), env("C")).parMapN(_ + _).default("x"), env("B"))
        .parImapN((_, _))(identity)
        .default(("y1", "y2"))

    val shadowed =
      (env("A").default("x"), ConfigValue.default("b"))
        .parImapN((_, _))(identity)
        .default(("y1", "y2"))

    val alternative =
      ((env("A"), env("C")).parTupled.alt(default(("a", "c"))).map(identity), env("B"))
        .parImapN((_, _))(identity)
        .default((("x", "y"), "z"))

    val replaced =
      (
        (env("A"), env("B")).parImapN((_, _))(identity).alt(default(("a", "b"))).map(identity),
        ConfigValue.default("c")
      ).parImapN((_, _))(identity)
        .default((("x", "y"), "z"))

    val optional =
      ((env("A"), env("B").option).parTupled.alt(default(("a", Option("b")))), env("C"))
        .parImapN((_, _))(identity)
        .default((("x", Option.empty[String]), "z"))

    val grouped =
      (
        (env("A"), env("C")).parTupled.alt(default(("a", "c"))),
        (env("B"), env("D")).parImapN((_, _))(identity)
      ).parImapN((_, _))(identity)
        .default((("x", "y"), ("z", "w")))

    def values[A](value: ConfigValue[Effect, A]): List[List[String]] =
      value.fields.toList.map(_.defaults.flatMap(_.value))

    checkMarkdown(
      value,
      """|| Key                      | Type     | Default      | Required |
         || ------------------------ | -------- | ------------ | -------- |
         || Environment variable `A` | `String` | `x` or `y1`¹ | No       |
         || Environment variable `B` | `String` | `y2`¹        | No¹      |
         |
         |¹ Only when environment variables `A` and `B` are missing."""
    ) and
      checkMarkdown(
        nested,
        """|| Key                      | Type     | Default | Required |
           || ------------------------ | -------- | ------- | -------- |
           || Environment variable `A` | `String` | `w`     | No¹,²    |
           || Environment variable `C` | `String` |         | No¹,²    |
           || Environment variable `B` | `String` | `y2`³   | No³      |
           |
           |¹ Defaults to `x` when environment variables `A` and `C` are missing, and environment variable `B` is set.
           |
           |² Defaults to `y1` when environment variables `A`, `C` and `B` are missing.
           |
           |³ Only when environment variables `A`, `C` and `B` are missing."""
      ) and
      checkMarkdown(
        shadowed,
        """|| Key                      | Type     | Default | Required |
           || ------------------------ | -------- | ------- | -------- |
           || Environment variable `A` | `String` | `y1`    | No       |"""
      ) and
      checkMarkdown(
        alternative,
        """|| Key                      | Type     | Default | Required |
           || ------------------------ | -------- | ------- | -------- |
           || Environment variable `A` | `String` |         | No¹,²    |
           || Environment variable `C` | `String` |         | No¹,²    |
           || Environment variable `B` | `String` | `z`³    | No³      |
           |
           |¹ Defaults to `(a,c)` when either environment variable `A` or `C` is missing, and environment variable `B` is set.
           |
           |² Defaults to `(x,y)` when either environment variable `A` or `C` is missing, and environment variable `B` is missing.
           |
           |³ Only when either environment variable `A` or `C` is missing, and environment variable `B` is missing."""
      ) and
      checkMarkdown(
        optional,
        """|| Key                      | Type     | Default | Required |
           || ------------------------ | -------- | ------- | -------- |
           || Environment variable `A` | `String` |         | No¹,²    |
           || Environment variable `B` | `String` |         | No¹,²    |
           || Environment variable `C` | `String` | `z`³    | No³      |
           |
           |¹ Defaults to `(a,Some(b))` when environment variable `A` is missing, and environment variable `C` is set.
           |
           |² Defaults to `(x,None)` when environment variables `A` and `C` are missing.
           |
           |³ Only when environment variables `A` and `C` are missing."""
      ) and
      checkMarkdown(
        grouped,
        """|| Key                      | Type     | Default | Required |
           || ------------------------ | -------- | ------- | -------- |
           || Environment variable `A` | `String` |         | No¹,²    |
           || Environment variable `C` | `String` |         | No¹,²    |
           || Environment variable `B` | `String` | `z`³    | No³      |
           || Environment variable `D` | `String` | `w`³    | No³      |
           |
           |¹ Defaults to `(a,c)` when either environment variable `A` or `C` is missing, and either environment variable `B` or `D` is set.
           |
           |² Defaults to `(x,y)` when either environment variable `A` or `C` is missing, and environment variables `B` and `D` are missing.
           |
           |³ Only when either environment variable `A` or `C` is missing, and environment variables `B` and `D` are missing."""
      ) and
      expect.eql(List(List("(a,c)", "(x,y)"), Nil, List("z")), values(alternative)) and
      expect.eql(List(List("(x,y)"), Nil), values(replaced))
  }

  test("default.split.merged") {
    val merged =
      (env("C").or(env("A").option.map(_.getOrElse("a"))), env("D"))
        .parImapN((_, _))(identity)
        .default(("x", "y"))

    val later =
      (env("C").map(identity).or(env("A").default("a").map(identity)), env("D"))
        .parImapN((_, _))(identity)
        .default(("x", "y"))

    val alternative =
      env("E").default("e").map(identity).or((prop("a"), default("x")).parMapN(_ + _))

    val nested =
      ((alternative, env("B")).parImapN((_, _))(identity), env("D"))
        .parImapN((_, _))(identity)
        .default((("m", "b"), "d"))

    checkMarkdown(
      merged,
      """|| Key                      | Type     | Default | Required |
         || ------------------------ | -------- | ------- | -------- |
         || Environment variable `C` | `String` |         | No¹      |
         || Environment variable `D` | `String` | `y`²    | No²      |
         |
         |¹ Defaults to `x` when environment variables `C`, `A` and `D` are missing.
         |
         |² Only when environment variables `C`, `A` and `D` are missing.
         |
         |When environment variable `C` is missing:
         |
         || Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `A` | `String` | No¹      |
         |
         |¹ Defaults to `x` when environment variables `C`, `A` and `D` are missing."""
    ) and
      checkMarkdown(
        later,
        """|| Key                             | Type     | Default     | Required |
           || ------------------------------- | -------- | ----------- | -------- |
           || Environment variable `C` or `A` | `String` | `a` or `x`¹ | No       |
           || Environment variable `D`        | `String` | `y`¹        | No¹      |
           |
           |¹ Only when environment variables `C`, `A` and `D` are missing."""
      ) and
      checkMarkdown(
        nested,
        """|| Key                                             | Type     | Default | Required |
           || ----------------------------------------------- | -------- | ------- | -------- |
           || Environment variable `E` or system property `a` | `String` | `m`¹    | No²      |
           || Environment variable `B`                        | `String` | `b`¹    | No¹      |
           || Environment variable `D`                        | `String` | `d`¹    | No¹      |
           |
           |¹ Only when environment variable `E`, system property `a`, and environment variables `B` and `D` are missing.
           |
           |² Defaults to `e` when environment variable `E` and system property `a` are missing."""
      )
  }

  test("default.base64") {
    checkMarkdown(
      env("A").base64.default("hello"),
      """|| Key                      | Type     | Default    | Required |
         || ------------------------ | -------- | ---------- | -------- |
         || Environment variable `A` | `Base64` | `aGVsbG8=` | No       |"""
    )
  }

  test("default.encoded") {
    checkMarkdown(
      env("API_TIMEOUT").as[Duration].default(Duration.Inf),
      """|| Key                                | Type       | Default | Required |
         || ---------------------------------- | ---------- | ------- | -------- |
         || Environment variable `API_TIMEOUT` | `Duration` | `Inf`   | No       |"""
    )
  }

  test("default.encoded.missing") {
    val port = env("API_PORT").as[Int].as(ConfigDecoder[Int].map(Port(_))).default(Port(9000))

    checkMarkdown(
      port,
      """|| Key                             | Type  | Default      | Required |
         || ------------------------------- | ----- | ------------ | -------- |
         || Environment variable `API_PORT` | `Int` | `Port(9000)` | No       |"""
    )
  }

  test("default.imap") {
    checkMarkdown(
      env("API_PORT").as[Int].imap(Port(_))(_.value).default(Port(9000)),
      """|| Key                             | Type  | Default | Required |
         || ------------------------------- | ----- | ------- | -------- |
         || Environment variable `API_PORT` | `Int` | `9000`  | No       |"""
    )
  }

  test("default.parImapN") {
    val value =
      (env("API_PORT").as[Int], env("API_TIMEOUT").as[FiniteDuration])
        .parImapN(ApiConfig.apply)(config => (config.port, config.timeout))
        .default(ApiConfig(3000, 20.seconds))

    checkMarkdown(
      value,
      """|| Key                                | Type             | Default       | Required |
         || ---------------------------------- | ---------------- | ------------- | -------- |
         || Environment variable `API_PORT`    | `Int`            | `3000`¹       | No¹      |
         || Environment variable `API_TIMEOUT` | `FiniteDuration` | `20 seconds`¹ | No¹      |
         |
         |¹ Only when environment variables `API_PORT` and `API_TIMEOUT` are missing."""
    )
  }

  test("default.parImapN.3") {
    val value =
      (env("A"), env("B").as[Int].option, env("C").secret)
        .parImapN((_, _, _))(identity)
        .default(("a", Some(1), Secret("c")))

    checkMarkdown(
      value,
      """|| Key                      | Type     | Default   | Required | Secret |
         || ------------------------ | -------- | --------- | -------- | ------ |
         || Environment variable `A` | `String` | `a`¹      | No¹      |        |
         || Environment variable `B` | `Int`    | `1`¹      | No       |        |
         || Environment variable `C` | `String` | Redacted¹ | No¹      | Yes    |
         |
         |¹ Only when environment variables `A`, `B` and `C` are missing."""
    )
  }

  test("default.tupled") {
    val value = (env("A"), env("B"), env("C")).tupled.default(("a", "b", "c"))

    expect.eql(
      List(List("a"), List("b"), List("c")),
      value.fields.toList.map(_.defaults.flatMap(_.value))
    )
  }

  test("defaults.encoded") {
    def encoded[A](value: ConfigValue[Effect, A]): List[Boolean] =
      value.fields.toList.map(_.defaults.exists(_.encoded))

    expect.eql(List(true), encoded(env("A").as[Int].default(1))) and
      expect.eql(List(true), encoded(env("A").as[Int].imap(Port(_))(_.value).default(Port(1)))) and
      expect.eql(
        List(false),
        encoded(env("A").as[Int].as(ConfigDecoder[Int].map(Port(_))).default(Port(1)))
      ) and
      expect.eql(List(false), encoded(env("A").map(identity).default("a"))) and
      expect.eql(List(false), encoded(env("A").default("a").option)) and
      expect.eql(List(false), encoded(env("A").secret.default(Secret("a")))) and
      expect.eql(List(false), encoded(env("A").as[Int]))
  }

  test("defaults.redacted") {
    def redacted[A](value: ConfigValue[Effect, A]): List[Boolean] =
      value.fields.toList.map(_.defaults.exists(_.redacted))

    expect.eql(List(true), redacted(env("A").secret.default(Secret("a")))) and
      expect.eql(List(true), redacted(env("A").redacted.default("a"))) and
      expect.eql(List(true), redacted(env("A").redacted.or(prop("b")).default("a"))) and
      expect.eql(List(false), redacted(env("A").secret.option)) and
      expect.eql(List(false), redacted(env("A").secret)) and
      expect.eql(List(false), redacted(env("A").default("a")))
  }

  test("describe") {
    checkMarkdown(
      env("API_PORT").as[Int].default(9000).describe("Port the API listens on"),
      """|| Key                             | Description             | Type  | Default | Required |
         || ------------------------------- | ----------------------- | ----- | ------- | -------- |
         || Environment variable `API_PORT` | Port the API listens on | `Int` | `9000`  | No       |"""
    )
  }

  test("describe.alternatives") {
    val first = env("A").describe("a").or(prop("b").describe("b"))
    val outer = env("A").or(prop("b")).describe("c")

    expect.eql(List(Some("a")), first.fields.toList.map(_.description)) and
      expect.eql(List(Some("c")), outer.fields.toList.map(_.description))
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

    expect.eql(
      List(Some("Host of the API"), Some("Address of the API")),
      address.fields.toList.map(_.description)
    ) and
      expect.eql(
        List(Some("Environment of the application"), Some("Port of the API")),
        port.fields.toList.map(_.description)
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
    expect.same(Nil, fields.toList) and
      expect.eql("", fields.renderMarkdown) and
      expect(fields.complete)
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
    expect.eql(List(List(ConfigKey.env("APP_ENV"))), fields.toList.map(_.keys)) and
      expect(!fields.complete)
  }

  test("ifS") {
    checkMarkdown(
      env("USE_TLS").as[Boolean].ifS(env("TLS_CERT"), ConfigValue.default("none")),
      """|| Key                            | Type      | Required |
         || ------------------------------ | --------- | -------- |
         || Environment variable `USE_TLS` | `Boolean` | Yes      |
         |
         |When environment variable `USE_TLS` is `true`:
         |
         || Key                             | Type     | Required |
         || ------------------------------- | -------- | -------- |
         || Environment variable `TLS_CERT` | `String` | Yes      |"""
    ) and
      checkMarkdown(
        env("USE_TLS")
          .as[Boolean]
          .ifS(
            env("A").default("a").or((env("B"), env("C")).parMapN(_ + _)),
            ConfigValue.default("none")
          ),
        """|| Key                            | Type      | Required |
           || ------------------------------ | --------- | -------- |
           || Environment variable `USE_TLS` | `Boolean` | Yes      |
           |
           |When environment variable `USE_TLS` is `true`:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No¹      |
           |
           |¹ Defaults to `a` when environment variables `A`, `B` and `C` are missing.
           |
           |When environment variable `USE_TLS` is `true`, and environment variable `A` is missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `B` | `String` | No¹      |
           || Environment variable `C` | `String` | No¹      |
           |
           |¹ Defaults to `a` when environment variables `A`, `B` and `C` are missing."""
      )
  }

  test("key.combined") {
    def parameter(name: String): ConfigValue[Effect, String] =
      ConfigValue.missing(ConfigKey.named("parameter", name, "from AWS SSM"))

    val value =
      (env("A"), prop("b"), env("C"), parameter("d"), parameter("e")).parTupled
        .or(env("F").map(f => (f, f, f, f, f)))

    val description =
      "environment variable A, system property b, environment variable C, and parameters d and e from AWS SSM are missing"

    checkMarkdown(
      parameter("d").or(parameter("e")),
      """|| Key                               | Required |
         || --------------------------------- | -------- |
         || Parameter `d` or `e` from AWS SSM | Yes      |"""
    ) and
      expect.eql(List(description), value.fields.toList.last.conditions.map(_.description))
  }

  test("key.escape") {
    val flag = ConfigValue.missing[Boolean](ConfigKey("key [a] *b* _c_ `d` \\e |f"))

    checkMarkdown(
      flag.ifS(prop("servers[0]"), ConfigValue.default("none")),
      """|| Key                                 | Required |
         || ----------------------------------- | -------- |
         || Key \[a\] \*b\* \_c\_ \`d\` \\e \|f | Yes      |
         |
         |When key \[a\] \*b\* \_c\_ \`d\` \\e |f is `true`:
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

  test("key.plural") {
    def address(name: String): ConfigValue[Effect, String] =
      ConfigValue.missing(ConfigKey.named("address", name))

    def fileAt(name: String): ConfigValue[Effect, String] =
      ConfigValue.missing(ConfigKey.named("file at", name, "with charset UTF-8"))

    def hoconAt(name: String): ConfigValue[Effect, String] =
      ConfigValue.missing(ConfigKey.named("hocon at path", name))

    def conditions[A](value: ConfigValue[Effect, A]): List[String] =
      value.fields.toList.flatMap(_.conditions.map(_.description))

    val fallback = env("C").map(c => (c, c))

    expect.eql(
      List("system properties a and b are missing"),
      conditions((prop("a"), prop("b")).parTupled.or(fallback))
    ) and
      expect.eql(
        List("addresses a and b are missing"),
        conditions((address("a"), address("b")).parTupled.or(fallback))
      ) and
      expect.eql(
        List("files at a and b with charset UTF-8 are missing"),
        conditions((fileAt("a"), fileAt("b")).parTupled.or(fallback))
      ) and
      expect.eql(
        List("hocon at paths a and b are missing"),
        conditions((hoconAt("a"), hoconAt("b")).parTupled.or(fallback))
      ) and
      expect.eql(
        List("environment variable A and system properties b and c are missing"),
        conditions((env("A"), prop("b"), prop("c")).parTupled.or(env("D").map(d => (d, d, d))))
      )
  }

  test("option") {
    checkMarkdown(
      env("API_TIMEOUT").as[Int].option,
      """|| Key                                | Type  | Required |
         || ---------------------------------- | ----- | -------- |
         || Environment variable `API_TIMEOUT` | `Int` | No       |"""
    )
  }

  test("option.combined") {
    val combined = (env("A"), env("B")).parTupled.option
    val default = (env("C"), env("D")).parTupled.default(("c", "d"))

    checkMarkdown(
      combined,
      """|| Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `A` | `String` | No¹      |
         || Environment variable `B` | `String` | No¹      |
         |
         |¹ Only when environment variables `A` and `B` are missing."""
    ) and
      checkMarkdown(
        (combined, default).parTupled,
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No¹      |
           || Environment variable `B` | `String` | No¹      |
           || Environment variable `C` | `String` | No²      |
           || Environment variable `D` | `String` | No²      |
           |
           |¹ Only when environment variables `A` and `B` are missing.
           |
           |² Defaults to `(c,d)` when environment variables `C` and `D` are missing."""
      ) and
      checkMarkdown(
        combined.alt(env("C").map(c => Option((c, c)))),
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No       |
           || Environment variable `B` | `String` | No       |
           |
           |When either environment variable `A` or `B` is missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `C` | `String` | No¹      |
           |
           |¹ Only when environment variables `A`, `B` and `C` are missing."""
      )
  }

  test("option.default") {
    checkMarkdown(
      env("API_TIMEOUT").as[Int].option.default(Some(20)),
      """|| Key                                | Type  | Default | Required |
         || ---------------------------------- | ----- | ------- | -------- |
         || Environment variable `API_TIMEOUT` | `Int` | `20`    | No       |"""
    )
  }

  test("option.default.imap") {
    checkMarkdown(
      env("API_PORT").as[Int].imap(Port(_))(_.value).option.default(Some(Port(9000))),
      """|| Key                             | Type  | Default | Required |
         || ------------------------------- | ----- | ------- | -------- |
         || Environment variable `API_PORT` | `Int` | `9000`  | No       |"""
    )
  }

  test("option.default.cases") {
    val value =
      env("APP_ENV")
        .as[Environment]
        .cases(environments) {
          case Local | Testing => env("API_PORT").as[Int].default(9000)
          case Production      => env("API_PORT").as[Int]
        }
        .option

    checkMarkdown(
      value,
      """|| Key                            | Type          | Required |
         || ------------------------------ | ------------- | -------- |
         || Environment variable `APP_ENV` | `Environment` | No       |
         |
         |When environment variable `APP_ENV` is `Local` or `Testing`:
         |
         || Key                             | Type  | Default | Required |
         || ------------------------------- | ----- | ------- | -------- |
         || Environment variable `API_PORT` | `Int` | `9000`  | No       |
         |
         |When environment variable `APP_ENV` is `Production`:
         |
         || Key                             | Type  | Required |
         || ------------------------------- | ----- | -------- |
         || Environment variable `API_PORT` | `Int` | Yes      |"""
    )
  }

  test("option.default.inner") {
    val expected =
      """|| Key                                | Type  | Required |
         || ---------------------------------- | ----- | -------- |
         || Environment variable `API_TIMEOUT` | `Int` | No       |"""

    checkMarkdown(env("API_TIMEOUT").as[Int].default(20).option, expected) and
      checkMarkdown(env("API_TIMEOUT").as[Int].default(20).map(identity).option, expected) and
      checkMarkdown(env("API_TIMEOUT").as[Int].default(20).option.default(None), expected) and
      expect.eql(
        List(List(List(ConfigKey.env("API_TIMEOUT")))),
        env("API_TIMEOUT").as[Int].default(20).option.fields.toList.map(_.defaults.map(_.keys))
      )
  }

  test("or") {
    checkMarkdown(
      env("API_PORT").or(prop("api.port")).as[Int].default(9000),
      """|| Key                                                           | Type  | Default | Required |
         || ------------------------------------------------------------- | ----- | ------- | -------- |
         || Environment variable `API_PORT` or system property `api.port` | `Int` | `9000`  | No       |"""
    )
  }

  test("or.composite") {
    checkMarkdown(
      (env("API_HOST"), env("API_PORT")).parMapN(_ ++ _).or(env("API_URL")),
      """|| Key                             | Type     | Required |
         || ------------------------------- | -------- | -------- |
         || Environment variable `API_HOST` | `String` | No¹      |
         || Environment variable `API_PORT` | `String` | No¹      |
         |
         |¹ Only when environment variables `API_HOST` and `API_PORT` are missing.
         |
         |When environment variables `API_HOST` and `API_PORT` are missing:
         |
         || Key                            | Type     | Required |
         || ------------------------------ | -------- | -------- |
         || Environment variable `API_URL` | `String` | Yes      |"""
    ) and
      checkMarkdown(
        (env("A").default("a"), env("B")).parTupled.or(env("C").map(c => (c, c))),
        """|| Key                      | Type     | Default | Required |
           || ------------------------ | -------- | ------- | -------- |
           || Environment variable `A` | `String` | `a`     | No       |
           || Environment variable `B` | `String` |         | No¹      |
           |
           |¹ Only when environment variables `A` and `B` are missing.
           |
           |When environment variables `A` and `B` are missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `C` | `String` | Yes      |"""
      )
  }

  test("or.composite.default") {
    val single = env("A").map(a => (a, a))
    val pair = (env("B"), env("C")).parTupled
    val partial = (env("B").default("b"), env("C")).parTupled
    val split = (env("B"), env("C")).parImapN(Database.apply)(db => (db.user, db.password))

    val last =
      """|| Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `B` | `String` | No¹,²    |
         || Environment variable `C` | `String` | No¹,²    |
         |
         |¹ Only when environment variables `B` and `C` are missing.
         |
         |² Defaults to `(x,y)` when environment variables `B`, `C` and `A` are missing.
         |
         |When environment variables `B` and `C` are missing:
         |
         || Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `A` | `String` | No²      |
         |
         |² Defaults to `(x,y)` when environment variables `B`, `C` and `A` are missing."""

    checkMarkdown(
      single.or(pair).default(("x", "y")),
      """|| Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `A` | `String` | No¹      |
         |
         |¹ Defaults to `(x,y)` when environment variables `A`, `B` and `C` are missing.
         |
         |When environment variable `A` is missing:
         |
         || Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `B` | `String` | No¹      |
         || Environment variable `C` | `String` | No¹      |
         |
         |¹ Defaults to `(x,y)` when environment variables `A`, `B` and `C` are missing."""
    ) and
      checkMarkdown(pair.or(single).default(("x", "y")), last) and
      checkMarkdown(pair.or(single).or(ConfigValue.default(("x", "y"))), last) and
      checkMarkdown(
        partial.or(single).default(("x", "y")),
        """|| Key                      | Type     | Default | Required |
           || ------------------------ | -------- | ------- | -------- |
           || Environment variable `B` | `String` | `b`     | No¹      |
           || Environment variable `C` | `String` |         | No¹,²    |
           |
           |¹ Defaults to `(x,y)` when environment variables `B`, `C` and `A` are missing.
           |
           |² Only when environment variables `B` and `C` are missing.
           |
           |When environment variables `B` and `C` are missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No¹      |
           |
           |¹ Defaults to `(x,y)` when environment variables `B`, `C` and `A` are missing."""
      ) and
      checkMarkdown(
        split.or(env("A").map(a => Database(a, a))).default(Database("x", "y")),
        """|| Key                      | Type     | Default | Required |
           || ------------------------ | -------- | ------- | -------- |
           || Environment variable `B` | `String` | `x`¹    | No²      |
           || Environment variable `C` | `String` | `y`¹    | No²      |
           |
           |¹ Only when environment variables `B`, `C` and `A` are missing.
           |
           |² Only when environment variables `B` and `C` are missing.
           |
           |When environment variables `B` and `C` are missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No³      |
           |
           |³ Defaults to `Database(x,y)` when environment variables `B`, `C` and `A` are missing."""
      )
  }

  test("or.default") {
    val expected =
      """|| Key                                             | Type     | Default | Required |
         || ----------------------------------------------- | -------- | ------- | -------- |
         || Environment variable `A` or system property `b` | `String` | `y`     | No       |"""

    checkMarkdown(env("A").default("x").or(prop("b").default("y")), expected) and
      checkMarkdown(env("A").or(prop("b")).default("y"), expected) and
      checkMarkdown(env("A").or(prop("b")).or(ConfigValue.default("y")), expected) and
      checkMarkdown(env("A").or(ConfigValue.default("x")).or(prop("b").default("y")), expected)
  }

  test("or.default.encoded") {
    val value =
      env("A")
        .as[Long]
        .imap(_.millis)(_.toMillis)
        .or(env("B").as[FiniteDuration])
        .default(10.seconds)

    checkMarkdown(
      value,
      """|| Key                      | Type   | Required |
         || ------------------------ | ------ | -------- |
         || Environment variable `A` | `Long` | No¹      |
         |
         |¹ Defaults to `10000` when environment variables `A` and `B` are missing.
         |
         |When environment variable `A` is missing:
         |
         || Key                      | Type             | Required |
         || ------------------------ | ---------------- | -------- |
         || Environment variable `B` | `FiniteDuration` | No²      |
         |
         |² Defaults to `10 seconds` when environment variables `A` and `B` are missing."""
    ) and
      expect.eql(
        "A=10000\n\n# When environment variable A is missing:\nB=10 seconds",
        value.fields.renderEnvFile
      )
  }

  test("or.default.mapped") {
    val value = env("A").or(env("B").default("b").map(b => s"$b/c"))

    checkMarkdown(
      value,
      """|| Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `A` | `String` | No       |
         |
         |When environment variable `A` is missing:
         |
         || Key                      | Type     | Default | Required |
         || ------------------------ | -------- | ------- | -------- |
         || Environment variable `B` | `String` | `b`     | No       |"""
    ) and
      expect.eql(
        "# A=\n\n# When environment variable A is missing:\nB=b",
        value.fields.renderEnvFile
      ) and
      checkMarkdown(
        env("A").or(ConfigValue.default("b").map(b => s"$b/c")),
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No       |"""
      )
  }

  test("or.default.wrapped") {
    val expected =
      """|| Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `A` | `String` | No       |"""

    checkMarkdown(env("A").or(ConfigValue.default("b").as[String]), expected) and
      checkMarkdown(env("A").or(ConfigValue.default("b").imap(identity)(identity)), expected) and
      checkMarkdown(
        env("A").or(ConfigValue.default("b").option.map(_.getOrElse("c"))),
        expected
      ) and
      checkMarkdown(
        env("A").or((ConfigValue.default("b"), ConfigValue.default("c")).parMapN(_ + _)),
        expected
      ) and
      checkMarkdown(env("A").or(ConfigValue.default("b") <* ConfigValue.default("c")), expected) and
      checkMarkdown(
        env("A").or(ConfigValue.default("b").default("c")),
        """|| Key                      | Type     | Default | Required |
           || ------------------------ | -------- | ------- | -------- |
           || Environment variable `A` | `String` | `c`     | No       |"""
      )
  }

  test("or.defaults") {
    val alternative = (env("B"), env("C")).parMapN(_ + _)

    checkMarkdown(
      env("A").default("a").or(alternative),
      """|| Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `A` | `String` | No¹      |
         |
         |¹ Defaults to `a` when environment variables `A`, `B` and `C` are missing.
         |
         |When environment variable `A` is missing:
         |
         || Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `B` | `String` | No¹      |
         || Environment variable `C` | `String` | No¹      |
         |
         |¹ Defaults to `a` when environment variables `A`, `B` and `C` are missing."""
    ) and
      checkMarkdown(
        env("A").default("a").or((env("B"), env("C")).mapN(_ + _)),
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No¹      |
           |
           |¹ Defaults to `a` when environment variables `A` and `B` are missing.
           |
           |When environment variable `A` is missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `B` | `String` | No¹      |
           || Environment variable `C` | `String` | No¹      |
           |
           |¹ Defaults to `a` when environment variables `A` and `B` are missing."""
      ) and
      checkMarkdown(
        env("A").redacted.default("a").or(alternative),
        """|| Key                      | Type     | Required | Secret |
           || ------------------------ | -------- | -------- | ------ |
           || Environment variable `A` | `String` | No¹      | Yes    |
           |
           |¹ Defaults to a redacted value when environment variables `A`, `B` and `C` are missing.
           |
           |When environment variable `A` is missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `B` | `String` | No¹      |
           || Environment variable `C` | `String` | No¹      |
           |
           |¹ Defaults to a redacted value when environment variables `A`, `B` and `C` are missing."""
      ) and
      checkMarkdown(
        env("A").option.or(alternative.map(Option(_))),
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No       |
           |
           |When environment variable `A` is missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `B` | `String` | No¹      |
           || Environment variable `C` | `String` | No¹      |
           |
           |¹ Only when environment variables `A`, `B` and `C` are missing."""
      ) and
      checkMarkdown(
        (env("A"), env("B")).parMapN(_ + _).default("ab").or(env("C")),
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No¹,²    |
           || Environment variable `B` | `String` | No¹,²    |
           |
           |¹ Only when environment variables `A` and `B` are missing.
           |
           |² Defaults to `ab` when environment variables `A`, `B` and `C` are missing.
           |
           |When environment variables `A` and `B` are missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `C` | `String` | No²      |
           |
           |² Defaults to `ab` when environment variables `A`, `B` and `C` are missing."""
      ) and
      checkMarkdown(
        (env("A").default("a"), env("B").default("b")).parMapN(_ + _).or(env("C")),
        """|| Key                      | Type     | Default | Required |
           || ------------------------ | -------- | ------- | -------- |
           || Environment variable `A` | `String` | `a`     | No       |
           || Environment variable `B` | `String` | `b`     | No       |
           |
           |When environment variables `A` and `B` are missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `C` | `String` | No       |"""
      )
  }

  test("or.defaults.mapped") {
    checkMarkdown(
      env("A").default("a").map(a => s"$a/c").or(env("B")),
      """|| Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `A` | `String` | No¹      |
         |
         |¹ Defaults to `a` when environment variables `A` and `B` are missing.
         |
         |When environment variable `A` is missing:
         |
         || Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `B` | `String` | No       |"""
    ) and
      checkMarkdown(
        env("A")
          .default("8080")
          .as[Int]
          .map(ApiConfig(_, 10.seconds))
          .or((env("B").as[Int], env("C").as[FiniteDuration]).parMapN(ApiConfig.apply)),
        """|| Key                      | Type  | Required |
           || ------------------------ | ----- | -------- |
           || Environment variable `A` | `Int` | No¹      |
           |
           |¹ Defaults to `8080` when environment variables `A`, `B` and `C` are missing.
           |
           |When environment variable `A` is missing:
           |
           || Key                      | Type             | Required |
           || ------------------------ | ---------------- | -------- |
           || Environment variable `B` | `Int`            | No²      |
           || Environment variable `C` | `FiniteDuration` | No²      |
           |
           |² Only when environment variables `A`, `B` and `C` are missing."""
      ) and
      checkMarkdown(
        env("A")
          .default("10000")
          .as[Long]
          .imap(_.millis)(_.toMillis)
          .or(env("B").as[FiniteDuration]),
        """|| Key                      | Type   | Required |
           || ------------------------ | ------ | -------- |
           || Environment variable `A` | `Long` | No¹      |
           |
           |¹ Defaults to `10000` when environment variables `A` and `B` are missing.
           |
           |When environment variable `A` is missing:
           |
           || Key                      | Type             | Required |
           || ------------------------ | ---------------- | -------- |
           || Environment variable `B` | `FiniteDuration` | No       |"""
      ) and
      checkMarkdown(
        env("A").default("a").map(a => s"$a/c").alt((env("B"), env("C")).parMapN(_ + _)),
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No¹      |
           |
           |¹ Defaults to `a` when environment variable `A` is missing, and either environment variable `B` or `C` is missing.
           |
           |When environment variable `A` is missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `B` | `String` | No       |
           || Environment variable `C` | `String` | No       |"""
      )
  }

  test("or.defaults.tupled") {
    val value =
      (env("A").as[Int].default(8080), default(10.seconds))
        .parMapN(ApiConfig.apply)
        .or((env("B").as[Int], env("C").as[FiniteDuration]).parMapN(ApiConfig.apply))

    checkMarkdown(
      value,
      """|| Key                      | Type  | Required |
         || ------------------------ | ----- | -------- |
         || Environment variable `A` | `Int` | No¹      |
         |
         |¹ Defaults to `8080` when environment variables `A`, `B` and `C` are missing.
         |
         |When environment variable `A` is missing:
         |
         || Key                      | Type             | Required |
         || ------------------------ | ---------------- | -------- |
         || Environment variable `B` | `Int`            | No²      |
         || Environment variable `C` | `FiniteDuration` | No²      |
         |
         |² Only when environment variables `A`, `B` and `C` are missing."""
    ) and
      expect.eql(
        "# A=8080\n\n# When environment variable A is missing:\n# B=\n# C=",
        value.fields.renderEnvFile
      ) and
      checkMarkdown(
        (env("A").default("a"), default("b"), default("c")).mapN(_ + _ + _).alt(env("D")),
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No¹      |
           |
           |¹ Defaults to `a` when environment variables `A` and `D` are missing.
           |
           |When environment variable `A` is missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `D` | `String` | No       |"""
      )
  }

  test("or.defaults.overridden") {
    val alternative = (env("B"), env("C")).parMapN(_ + _)

    val expected =
      """|| Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `A` | `String` | No       |
         |
         |When environment variable `A` is missing:
         |
         || Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `B` | `String` | No¹      |
         || Environment variable `C` | `String` | No¹      |
         |
         |¹ Defaults to `bc` when environment variables `A`, `B` and `C` are missing."""

    checkMarkdown(env("A").default("a").or(alternative.default("bc")), expected) and
      checkMarkdown(env("A").default("a").alt(alternative.default("bc")), expected) and
      checkMarkdown(
        env("A").or(ConfigValue.default("a")).or(alternative.default("bc")),
        expected
      ) and
      checkMarkdown(
        env("A").default("a").map(Option(_)).or(alternative.option),
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No       |
           |
           |When environment variable `A` is missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `B` | `String` | No¹      |
           || Environment variable `C` | `String` | No¹      |
           |
           |¹ Only when environment variables `A`, `B` and `C` are missing."""
      ) and
      checkMarkdown(
        env("A").default("a").or(env("B").default("b")).or((env("C"), env("D")).parMapN(_ + _)),
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No       |
           |
           |When environment variable `A` is missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `B` | `String` | No¹      |
           |
           |¹ Defaults to `b` when environment variables `A`, `B`, `C` and `D` are missing.
           |
           |When environment variables `A` and `B` are missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `C` | `String` | No¹      |
           || Environment variable `D` | `String` | No¹      |
           |
           |¹ Defaults to `b` when environment variables `A`, `B`, `C` and `D` are missing."""
      )
  }

  test("or.defaults.outer") {
    val alternative = (env("B"), env("C")).parMapN(_ + _)

    val expected =
      """|| Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `A` | `String` | No¹      |
         |
         |¹ Defaults to `x` when environment variables `A`, `B` and `C` are missing.
         |
         |When environment variable `A` is missing:
         |
         || Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `B` | `String` | No¹      |
         || Environment variable `C` | `String` | No¹      |
         |
         |¹ Defaults to `x` when environment variables `A`, `B` and `C` are missing."""

    checkMarkdown(
      env("A").default("a").map(a => s"$a/c").or(alternative).default("x"),
      expected
    ) and
      checkMarkdown(
        (env("A").default("a"), default("c")).parMapN(_ + _).or(alternative).default("x"),
        expected
      ) and
      checkMarkdown(
        env("A").default("a").map(a => s"$a/c").or(alternative).option,
        """|| Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `A` | `String` | No       |
           |
           |When environment variable `A` is missing:
           |
           || Key                      | Type     | Required |
           || ------------------------ | -------- | -------- |
           || Environment variable `B` | `String` | No¹      |
           || Environment variable `C` | `String` | No¹      |
           |
           |¹ Only when environment variables `A`, `B` and `C` are missing."""
      )
  }

  test("or.defaults.outer.merged") {
    checkMarkdown(
      env("C").alt(env("A").map(identity)).or(env("B")).default("x"),
      """|| Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `C` | `String` | No¹      |
         |
         |¹ Defaults to `x` when environment variables `C`, `A` and `B` are missing.
         |
         |When environment variable `C` is missing:
         |
         || Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `A` | `String` | No¹      |
         |
         |¹ Defaults to `x` when environment variables `C`, `A` and `B` are missing.
         |
         |When environment variables `C` and `A` are missing:
         |
         || Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `B` | `String` | No¹      |
         |
         |¹ Defaults to `x` when environment variables `C`, `A` and `B` are missing."""
    )
  }

  test("or.sequential") {
    checkMarkdown(
      (env("A"), env("B")).tupled.or(env("C").map(c => (c, c))),
      """|| Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `A` | `String` | No       |
         || Environment variable `B` | `String` | No¹      |
         |
         |¹ Only when environment variable `A` is missing.
         |
         |When environment variable `A` is missing:
         |
         || Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `C` | `String` | Yes      |"""
    )
  }

  test("or.suspend.default") {
    checkMarkdown(
      (env("A"), env("B")).parMapN(_ + _).or(ConfigValue.suspend(env("C"))).default("x"),
      """|| Key                      | Type     | Required |
         || ------------------------ | -------- | -------- |
         || Environment variable `A` | `String` | No¹      |
         || Environment variable `B` | `String` | No¹      |
         |
         |¹ Defaults to `x` when environment variables `A` and `B` are missing."""
    )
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
         || Environment variable `API_PORT`    | `Int`    | `9000`  | No       |        |
         || Environment variable `API_KEY`     | `String` |         | Yes      | Yes    |
         || Environment variable `API_TIMEOUT` | `Int`    |         | No       |        |"""
    )
  }

  val api: ConfigValue[Effect, (Secret[String], Option[String], Int, FiniteDuration)] =
    (
      env("API_KEY").secret,
      env("API_HOST").option,
      env("API_PORT").or(prop("api.port")).as[Int].default(9000),
      env("API_TIMEOUT").as[FiniteDuration].default(20.seconds).describe("Timeout for requests")
    ).parTupled

  test("renderConfigMap") {
    expect.eql(
      """|apiVersion: v1
         |kind: ConfigMap
         |metadata:
         |  name: api
         |data:
         |  # API_KEY: ""
         |  # API_HOST: ""
         |  API_PORT: "9000"
         |
         |  # Timeout for requests
         |  API_TIMEOUT: "20 seconds"""".stripMargin,
      api.fields.renderConfigMap("api")
    )
  }

  test("renderConfigMap.empty") {
    expect.eql(
      """|apiVersion: v1
         |kind: ConfigMap
         |metadata:
         |  name: "1api"
         |data: {}""".stripMargin,
      ConfigValue.default(1).fields.renderConfigMap("1api")
    )
  }

  test("renderConfigMap.escape") {
    val text = "\\\"\t" + List(0x07, 0x85, 0x2028).map(_.toChar).mkString + "é"
    val lines = env("A").default(text).fields.renderConfigMap("api").split("\n").toList
    expect.eql("  A: \"\\\\\\\"\\t\\u0007\\u0085\\u2028é\"", lines.last)
  }

  test("renderConfigMap.names") {
    val value =
      (
        env("true").default("a"),
        env(".inf").default("b"),
        env("1").default("c"),
        env("D E").default("d")
      ).parTupled

    expect.eql(
      List("  \"true\": \"a\"", "  \".inf\": \"b\"", "  # \"1\": \"\"", "  # \"D E\": \"\""),
      value.fields.renderConfigMap("api").split("\n").toList.takeRight(4)
    )
  }

  test("renderEnvFile") {
    expect.eql(
      """|# API_KEY=
         |# API_HOST=
         |API_PORT=9000
         |
         |# Timeout for requests
         |API_TIMEOUT=20 seconds""".stripMargin,
      api.fields.renderEnvFile
    )
  }

  test("renderEnvFile.alternatives") {
    val first = (env("A").default("a"), env("B")).parTupled
    val second = (env("C").default("c"), env("D").default("d")).parTupled

    expect.eql(
      """|# A=
         |# B=
         |
         |# When environment variables A and B are missing:
         |# C=
         |# D=""".stripMargin,
      first.or(second).fields.renderEnvFile
    ) and
      expect.eql(
        """|# A=
           |# B=
           |
           |# When environment variable B is missing:
           |# C=
           |# D=""".stripMargin,
        first.alt(second).fields.renderEnvFile
      )
  }

  test("renderEnvFile.cases") {
    val value =
      env("APP_ENV").as[Environment].cases(environments) {
        case Local | Testing => env("API_PORT").as[Int].default(9000)
        case Production      =>
          (
            env("API_PORT").as[Int],
            env("API_HOST").default("0.0.0.0").describe("Host to bind to")
          ).parMapN((port, _) => port)
      }

    expect.eql(
      """|# APP_ENV=
         |
         |# When environment variable APP_ENV is Local or Testing:
         |# API_PORT=9000
         |
         |# When environment variable APP_ENV is Production:
         |# API_PORT=
         |
         |# Host to bind to
         |API_HOST=0.0.0.0""".stripMargin,
      value.fields.renderEnvFile
    )
  }

  test("renderEnvFile.describe") {
    val value =
      (
        env("A").default("a"),
        env("B").default("b").describe("First line\n\nsecond line"),
        env("C").default("c")
      ).parTupled

    expect.eql(
      """|A=a
         |
         |# First line
         |#
         |# second line
         |B=b
         |
         |C=c""".stripMargin,
      value.fields.renderEnvFile
    )
  }

  test("renderEnvFile.empty") {
    expect.eql("", ConfigValue.default(1).fields.renderEnvFile) and
      expect.eql("", prop("a").default("a").fields.renderEnvFile) and
      expect.eql(
        "",
        ConfigValue
          .missing[String](ConfigKey.named("environment variable", "A"))
          .fields
          .renderEnvFile
      )
  }

  test("renderEnvFile.grouped") {
    val value =
      (env("API_PORT").as[Int], env("API_HOST").default("localhost"))
        .parMapN((_, _))
        .default((9000, "0.0.0.0"))

    val inner = (env("A").default("x"), env("B")).parMapN(_ + _).default("y")

    expect.eql("# API_PORT=\n# API_HOST=", value.fields.renderEnvFile) and
      expect.eql("# A=\n# B=", inner.fields.renderEnvFile)
  }

  test("renderEnvFile.grouped.secret") {
    val key = ConfigKey.env("API_KEY")
    val host = ConfigKey.env("API_HOST")
    val value =
      (env("API_KEY").secret, env("API_HOST").default("localhost"))
        .parMapN((_, _))
        .default((Secret("key"), "0.0.0.0"))

    expect.eql("# API_KEY=\n# API_HOST=", value.fields.renderEnvFile) and
      expect.eql(
        List(List(List(key, host)), List(List(host), List(key, host))),
        value.fields.toList.map(_.defaults.map(_.keys))
      )
  }

  test("renderEnvFile.inexact") {
    val value =
      (
        env("API_PORT").as[Int].as(ConfigDecoder[Int].map(Port(_))).default(Port(9000)),
        env("API_HOST").map(identity).default("localhost")
      ).parTupled

    expect.eql("# API_PORT=\n# API_HOST=", value.fields.renderEnvFile)
  }

  test("renderEnvFile.option") {
    val value =
      (
        env("A").default("a").option,
        env("B").as[Int].option.default(Some(1)),
        (env("C").default("c"), env("D")).parTupled.option
      ).parTupled

    expect.eql("# A=\nB=1\n# C=\n# D=", value.fields.renderEnvFile)
  }

  test("renderEnvFile.split") {
    val value =
      (env("API_PORT").as[Int], env("API_TIMEOUT").as[FiniteDuration])
        .parImapN(ApiConfig.apply)(config => (config.port, config.timeout))
        .default(ApiConfig(3000, 20.seconds))

    val mixed =
      (env("API_PORT").as[Int], prop("api.timeout").as[FiniteDuration])
        .parImapN(ApiConfig.apply)(config => (config.port, config.timeout))
        .default(ApiConfig(3000, 20.seconds))

    val inner =
      (env("A").default("x"), env("B")).parImapN((_, _))(identity).default(("y1", "y2"))

    expect.eql("API_PORT=3000\nAPI_TIMEOUT=20 seconds", value.fields.renderEnvFile) and
      expect.eql("# API_PORT=3000", mixed.fields.renderEnvFile) and
      expect.eql("# api.timeout=20 seconds", mixed.fields.renderProperties) and
      expect.eql("A=y1\nB=y2", inner.fields.renderEnvFile)
  }

  test("renderEnvFile.values") {
    val value =
      (
        env("A").default("a#b"),
        env("B").default(" b"),
        env("C").default("c\nd"),
        env("D").default("$d"),
        env("E").default("\"e\""),
        env("F G").default("f"),
        env("H").default(""),
        env("I").default("i j=k")
      ).parTupled

    expect.eql(
      """|# A=
         |# B=
         |# C=
         |# D=
         |# E=
         |# F G=
         |H=
         |I=i j=k""".stripMargin,
      value.fields.renderEnvFile
    )
  }

  test("renderProperties") {
    val value =
      (
        prop("a b").default(" x\\y\n"),
        prop("c=d").default("é"),
        prop("#e").default("f:g #h"),
        env("I").or(prop("i")).default("i")
      ).parTupled

    expect.eql("api.port=9000", api.fields.renderProperties) and
      expect.eql(
        List("a\\ b=\\ x\\\\y\\n", "c\\=d=\\u00E9", "\\#e=f:g #h", "i=i").mkString("\n"),
        value.fields.renderProperties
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
      """|| Key                            | Type     | Default  | Required | Secret |
         || ------------------------------ | -------- | -------- | -------- | ------ |
         || Environment variable `API_KEY` | `String` | Redacted | No       | Yes    |"""

    checkMarkdown(env("API_KEY").secret.default(Secret("key")), expected) and
      checkMarkdown(env("API_KEY").redacted.default("key"), expected) and
      expect.eql(
        List(Nil),
        env("API_KEY").redacted.default("key").fields.toList.map(_.defaults.flatMap(_.value))
      )
  }

  test("secret.default.decoder") {
    val expected =
      """|| Key                            | Type     | Default  | Required | Secret |
         || ------------------------------ | -------- | -------- | -------- | ------ |
         || Environment variable `API_KEY` | `String` | Redacted | No       | Yes    |"""

    checkMarkdown(env("API_KEY").as[Secret[String]].default(Secret("key")), expected) and
      checkMarkdown(env("API_KEY").as(ConfigDecoder[String].redacted).default("key"), expected)
  }

  test("secret.default.grouped") {
    val mapped =
      (env("DB_USER"), env("DB_PASSWORD").redacted)
        .parMapN(Database.apply)
        .default(Database("admin", "password"))

    val tupled =
      (env("DB_USER"), env("DB_PASSWORD").redacted).parTupled
        .default(("admin", "password"))

    val imapped =
      (env("DB_USER"), env("DB_PASSWORD").redacted)
        .parImapN(Database.apply)(database => (database.user, database.password))
        .default(Database("admin", "password"))

    val expected =
      """|| Key                                | Type     | Required | Secret |
         || ---------------------------------- | -------- | -------- | ------ |
         || Environment variable `DB_USER`     | `String` | No¹      |        |
         || Environment variable `DB_PASSWORD` | `String` | No¹      | Yes    |
         |
         |¹ Defaults to a redacted value when environment variables `DB_USER` and `DB_PASSWORD` are missing."""

    checkMarkdown(mapped, expected) and
      checkMarkdown(tupled, expected) and
      checkMarkdown(
        imapped,
        """|| Key                                | Type     | Default   | Required | Secret |
           || ---------------------------------- | -------- | --------- | -------- | ------ |
           || Environment variable `DB_USER`     | `String` | `admin`¹  | No¹      |        |
           || Environment variable `DB_PASSWORD` | `String` | Redacted¹ | No¹      | Yes    |
           |
           |¹ Only when environment variables `DB_USER` and `DB_PASSWORD` are missing."""
      ) and
      expect.eql(List(Nil, Nil), mapped.fields.toList.map(_.defaults.flatMap(_.value))) and
      expect.eql(List(Nil, Nil), tupled.fields.toList.map(_.defaults.flatMap(_.value))) and
      expect.eql(List(List("admin"), Nil), imapped.fields.toList.map(_.defaults.flatMap(_.value)))
  }

  test("secret.default.imap") {
    checkMarkdown(
      env("API_KEY").imap(_.trim)(_.trim).secret.default(Secret("key")),
      """|| Key                            | Type     | Default  | Required | Secret |
         || ------------------------------ | -------- | -------- | -------- | ------ |
         || Environment variable `API_KEY` | `String` | Redacted | No       | Yes    |"""
    )
  }

  test("select") {
    val offset = env("OFFSET").map(_ => (_: String) => 1)

    checkMarkdown(
      env("PORT").map(_.asLeft[Int]).select(offset),
      """|| Key                         | Type     | Required |
         || --------------------------- | -------- | -------- |
         || Environment variable `PORT` | `String` | Yes      |
         |
         |When the value of environment variable `PORT` requires it:
         |
         || Key                           | Type     | Required |
         || ----------------------------- | -------- | -------- |
         || Environment variable `OFFSET` | `String` | Yes      |"""
    ) and
      checkMarkdown(
        env("PORT").or(env("HTTP_PORT")).map(_.asLeft[Int]).select(offset),
        """|| Key                                        | Type     | Required |
           || ------------------------------------------ | -------- | -------- |
           || Environment variable `PORT` or `HTTP_PORT` | `String` | Yes      |
           |
           |When the value of environment variable `PORT` or `HTTP_PORT` requires it:
           |
           || Key                           | Type     | Required |
           || ----------------------------- | -------- | -------- |
           || Environment variable `OFFSET` | `String` | Yes      |"""
      ) and
      checkMarkdown(
        env("A").as[Int].or(env("PORT").map(_.asLeft[Int]).select(offset)),
        """|| Key                      | Type  | Required |
           || ------------------------ | ----- | -------- |
           || Environment variable `A` | `Int` | No       |
           |
           |When environment variable `A` is missing:
           |
           || Key                         | Type     | Required |
           || --------------------------- | -------- | -------- |
           || Environment variable `PORT` | `String` | Yes      |
           |
           |When environment variable `A` is missing, and the value of environment variable `PORT` requires it:
           |
           || Key                           | Type     | Required |
           || ----------------------------- | -------- | -------- |
           || Environment variable `OFFSET` | `String` | Yes      |"""
      )
  }

  test("suspend") {
    val fields = ConfigValue.suspend(env("A")).fields
    expect.same(Nil, fields.toList) and
      expect(!fields.complete)
  }

  test("toString") {
    val value =
      (env("API_PORT").as[Int].default(9000).describe("Port"), env("API_KEY").secret).parTupled
    val expected =
      "ConfigFields(ConfigField(environment variable API_PORT, description = Port, type = Int, default = 9000), ConfigField(environment variable API_KEY, type = String, required, secret))"
    val redacted =
      "ConfigFields(ConfigField(environment variable API_KEY, type = String, default redacted, secret))"
    def defaults[A](value: ConfigValue[Effect, A]): List[String] =
      value.fields.toList.flatMap(_.defaults.map(_.toString))

    expect.eql(expected, value.fields.toString) and
      expect.eql(redacted, env("API_KEY").secret.default(Secret("key")).fields.toString) and
      expect.eql(
        List(
          "ConfigDefault(value = (a,b), combined, keys = environment variable A, environment variable B, when either environment variable A or B is missing)",
          "ConfigDefault(combined, keys = environment variable A, environment variable B, when either environment variable A or B is missing)"
        ),
        defaults((env("A"), env("B")).parTupled.alt(default(("a", "b"))))
      ) and
      expect.eql(
        List("ConfigDefault(redacted, keys = environment variable API_KEY)"),
        defaults(env("API_KEY").secret.default(Secret("key")))
      ) and
      expect.eql(List("ConfigDefault(keys = environment variable A)"), defaults(env("A").option))
  }

  test("traverse") {
    val names = List("A", "B", "C")
    val keys = names.map(name => List(ConfigKey.env(name)))

    def check[A](value: ConfigValue[Effect, A]): Expectations =
      expect.eql(keys, value.fields.toList.map(_.keys)) and expect(value.fields.complete)

    check(names.traverse(env)) and
      check(names.map(env).sequence) and
      check(names.traverseVoid(env)) and
      check(names.toVector.traverse(env))
  }

  test("typeName.alternatives") {
    val timeout =
      env("TIMEOUT").as[FiniteDuration].or(env("TIMEOUT_SECONDS").as[Int].map(_.seconds))

    val millis = timeout.or(prop("timeout.millis").as[Long].map(_.millis))

    expect.eql(List(Some("Int")), typeNames(env("A").as[Int].or(prop("b").as[Int]))) and
      expect.eql(List(Some("FiniteDuration or Int")), typeNames(timeout)) and
      checkMarkdown(
        timeout,
        """|| Key                                                 | Type                      | Required |
           || --------------------------------------------------- | ------------------------- | -------- |
           || Environment variable `TIMEOUT` or `TIMEOUT_SECONDS` | `FiniteDuration` or `Int` | Yes      |"""
      ) and
      checkMarkdown(
        millis,
        """|| Key                                                                                   | Type                              | Required |
           || ------------------------------------------------------------------------------------- | --------------------------------- | -------- |
           || Environment variable `TIMEOUT`, `TIMEOUT_SECONDS` or system property `timeout.millis` | `FiniteDuration`, `Int` or `Long` | Yes      |"""
      ) and
      checkMarkdown(
        env("A").as[Int].or(env("B").as[Long].map(_.toInt)).or(env("C").as[Int]),
        """|| Key                                  | Type                   | Required |
           || ------------------------------------ | ---------------------- | -------- |
           || Environment variable `A`, `B` or `C` | `Int`, `Long` or `Int` | Yes      |"""
      ) and
      checkMarkdown(
        env("A").as[Int].or(env("B").as[Int]).alt(env("C").as[Long].map(_.toInt)),
        """|| Key                                  | Type                   | Required |
           || ------------------------------------ | ---------------------- | -------- |
           || Environment variable `A`, `B` or `C` | `Int`, `Int` or `Long` | Yes      |"""
      )
  }

  test("typeName.base64") {
    expect.eql(List(Some("Base64")), typeNames(env("A").base64))
  }

  test("typeName.imap") {
    val codec = ConfigCodec[String, Int].imap(Port(_))(_.value)

    expect.eql(List(Some("Int")), typeNames(env("A").as[Int].imap(Port(_))(_.value))) and
      expect.eql(List(Some("Int")), typeNames(env("A").as(codec))) and
      expect.eql(List(Some("String")), typeNames(env("A").imap(_.trim)(identity).as[Int]))
  }

  test("typeName.mapped") {
    val decoder = ConfigDecoder[String, Int].map(Port(_))

    expect.eql(List(Some("Int")), typeNames(env("A").as[Int].map(_ + 1))) and
      expect.eql(List(Some("Int")), typeNames(env("A").as(decoder))) and
      expect.eql(List(Some("String")), typeNames(env("A").map(_.trim).as[Int]))
  }

  test("typeName.outermost") {
    val even = ConfigDecoder[Int].mapOption("Even")(Some(_).filter(_ % 2 == 0))
    val doubled = ConfigDecoder[Int].map(_ * 2)

    expect.eql(List(Some("Even")), typeNames(env("A").as[Int].as(even))) and
      expect.eql(List(Some("Int")), typeNames(env("A").as[Int].as(doubled)))
  }

  test("typeName.source") {
    val key = ConfigKey("a")
    val typed = ConfigValue.source(key, "Port")(ConfigValue.missing[Int](key))
    val untyped = ConfigValue.source(key)(ConfigValue.missing[Int](key))

    expect.eql(List(Some("String")), typeNames(env("A"))) and
      expect.eql(List(Some("String")), typeNames(prop("a"))) and
      expect.eql(List(Some("Port")), typeNames(typed)) and
      expect.eql(List(None), typeNames(untyped)) and
      expect.eql(List(None), typeNames(ConfigValue.missing[String](key)))
  }

  test("typeName.simplified") {
    val typeName =
      s"eu.timepit.refined.api.Refined$$package.Refined[scala.Int, eu.timepit.refined.numeric.Greater[0]]"
    val value = env("A").as(ConfigDecoder[String].mapOption(typeName)(_ => None: Option[Int]))

    expect.eql(List(Some(typeName)), typeNames(value)) and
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

    expect.eql(List(Some(typeName)), typeNames(value)) and
      checkMarkdown(
        value,
        """|| Key                      | Type          | Required |
           || ------------------------ | ------------- | -------- |
           || Environment variable `A` | `Environment` | Yes      |"""
      )
  }

  test("whenS") {
    checkMarkdown(
      env("USE_TLS").as[Boolean].whenS(env("TLS_CERT")),
      """|| Key                            | Type      | Required |
         || ------------------------------ | --------- | -------- |
         || Environment variable `USE_TLS` | `Boolean` | Yes      |
         |
         |When environment variable `USE_TLS` is `true`:
         |
         || Key                             | Type     | Required |
         || ------------------------------- | -------- | -------- |
         || Environment variable `TLS_CERT` | `String` | Yes      |"""
    )
  }
}
