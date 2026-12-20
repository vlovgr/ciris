/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package example

import cats.syntax.all._
import ciris._
import weaver.FunSuite

object CustomRendererSuite extends FunSuite {
  def renderList(fields: ConfigFields): String =
    fields.toList
      .map { field =>
        val details =
          field.typeName.map(code).toList ++
            field.description.toList ++
            field.defaults.flatMap(renderDefault(field, _)) ++
            (if (field.optional) Nil else List("required")) ++
            (if (field.secret) List("secret") else Nil) ++
            field.conditions.map(condition => s"when ${condition.markdown}")

        s"- ${field.keys.map(renderKey).mkString(" or ").capitalize}: ${details.mkString(", ")}"
      }
      .mkString("\n")

  def renderEnvironment(fields: ConfigFields): String =
    fields.toList
      .flatMap { field =>
        field.keys.collectFirst { case ConfigKey.Env(name) => name }.map { name =>
          val value =
            if (field.combinedAlternative) None
            else field.defaults.lastOption.filter(_.encoded).flatMap(_.value)

          s"- $name=${value.getOrElse("")}"
        }
      }
      .mkString("\n")

  def renderKey(key: ConfigKey): String =
    key match {
      case ConfigKey.Named(prefix, name, suffix) =>
        List(prefix, code(name), suffix).filter(_.nonEmpty).mkString(" ")
      case key =>
        key.description
    }

  def renderDefault(field: ConfigField, default: ConfigDefault): Option[String] = {
    val value = if (default.redacted) Some("redacted") else default.value.map(code)
    val when =
      if (default.conditions.nonEmpty) Some(default.conditions.map(_.markdown).mkString(" and "))
      else if (default.keys == field.keys) None
      else Some(s"${default.keys.map(renderKey).mkString(" and ")} are missing")

    value.map(value => s"defaults to $value${when.fold("")(when => s" when $when")}")
  }

  def code(text: String): String =
    s"`$text`"

  val config =
    (
      env("API_PORT").as[Int].default(9000).describe("Port to listen on"),
      env("API_KEY").or(prop("api.key")).secret,
      env("TLS").as[Boolean].ifS(env("TLS_CERT"), default("none")),
      (env("DB_HOST"), env("DB_PORT").default("5432")).parTupled
        .or(env("DB_URL").map(url => (url, url))),
      ConfigValue
        .missing[String](ConfigKey.named("parameter", "token", "from AWS SSM"))
        .secret
        .default(Secret("token"))
    ).parTupled

  test("renderList") {
    expect.eql(
      """|- Environment variable `API_PORT`: `Int`, Port to listen on, defaults to `9000`
         |- Environment variable `API_KEY` or system property `api.key`: `String`, required, secret
         |- Environment variable `TLS`: `Boolean`, required
         |- Environment variable `TLS_CERT`: `String`, required, when environment variable `TLS` is `true`
         |- Environment variable `DB_HOST`: `String`
         |- Environment variable `DB_PORT`: `String`, defaults to `5432`
         |- Environment variable `DB_URL`: `String`, required, when environment variables `DB_HOST` and `DB_PORT` are missing
         |- Parameter `token` from AWS SSM: defaults to redacted, secret""".stripMargin,
      renderList(config.fields)
    )
  }

  test("renderEnvironment") {
    expect.eql(
      """|- API_PORT=9000
         |- API_KEY=
         |- TLS=
         |- TLS_CERT=
         |- DB_HOST=
         |- DB_PORT=
         |- DB_URL=""".stripMargin,
      renderEnvironment(config.fields)
    )
  }
}
