/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris.circe

import cats.effect.IO
import cats.syntax.all._
import ciris._
import io.circe.Json
import io.circe.syntax._
import munit.{CatsEffectSuite, ScalaCheckEffectSuite}
import org.scalacheck.Arbitrary.arbitrary
import org.scalacheck.Gen
import org.scalacheck.Prop.forAll

final class CirceSpec extends CatsEffectSuite with ScalaCheckEffectSuite {
  val jsonGen: Gen[Json] = {
    val leaf =
      Gen.oneOf(
        Gen.const(Json.Null),
        arbitrary[Boolean].map(Json.fromBoolean),
        arbitrary[Int].map(Json.fromInt),
        arbitrary[Double].map(Json.fromDoubleOrNull),
        arbitrary[String].map(Json.fromString)
      )

    Gen.oneOf(
      leaf,
      Gen.listOf(leaf).map(Json.fromValues),
      Gen.listOf(Gen.zip(arbitrary[String], leaf)).map(Json.fromFields)
    )
  }

  property("jsonConfigDecoder.roundTrip") {
    val codec = jsonConfigDecoder.asInstanceOf[ConfigCodec[String, Json]]
    forAll(jsonGen) { json =>
      assertEquals(codec.decode(None, codec.encode(json)), Right(json))
    }
  }

  test("jsonConfigDecoder.default") {
    val json = Json.obj("port" -> 9000.asJson, "hosts" -> List("a", "b").asJson)
    val value = env("API").as[Json].default(json)
    assertEquals(
      value.fields.toList.map(_.defaultValue),
      List(Some("""{"port":9000,"hosts":["a","b"]}"""))
    )
  }

  test("circeConfigCodec") {
    val codec = circeConfigCodec[List[Int]]("List[Int]")
    assertEquals(codec.encode(List(80, 443)), "[80,443]")
    assertEquals(codec.decode(None, codec.encode(List(80, 443))), Right(List(80, 443)))
    assertEquals(codec.typeName, Some("List[Int]"))
  }

  test("circeConfigDecoder.success") {
    default("123").as[Int](circeConfigDecoder("Int")).load[IO].assertEquals(123)

  }

  test("circeConfigDecoder.invalid") {
    checkError(
      ConfigValue.default("\"abc\"").as[Int](circeConfigDecoder("Int")),
      """Unable to decode json "abc" to Int"""
    )
  }

  test("circeConfigDecoder.invalid.redacted") {
    checkError(
      ConfigValue.default("\"abc\"").as[Int](circeConfigDecoder("Int")).redacted,
      "Unable to decode json to Int"
    )
  }

  test("circeConfigDecoder.invalid.loaded") {
    checkError(
      ConfigValue.loaded(ConfigKey("key"), "\"abc\"").as[Int](circeConfigDecoder("Int")),
      """Key with json "abc" cannot be decoded to Int"""
    )
  }

  test("circeConfigDecoder.invalid.loaded.redacted") {
    checkError(
      ConfigValue.loaded(ConfigKey("key"), "\"abc\"").as[Int](circeConfigDecoder("Int")).redacted,
      "Key cannot be decoded to Int"
    )
  }

  test("circeConfigDecoder.typeName") {
    val fields = env("A").as[Int](circeConfigDecoder("Int")).fields
    assertEquals(fields.toList.map(_.typeName), List(Some("Int")))
  }

  test("jsonConfigDecoder.success") {
    default("123")
      .as[Json]
      .load[IO]
      .map(_.asNumber.flatMap(_.toInt).contains(123))
      .assert
  }

  test("jsonConfigDecoder.invalid") {
    checkError(
      ConfigValue.default("abc").as[Json],
      "Unable to parse value abc as json"
    )
  }

  test("jsonConfigDecoder.invalid.redacted") {
    checkError(
      ConfigValue.default("abc").as[Json].redacted,
      "Unable to parse value as json"
    )
  }

  test("jsonConfigDecoder.invalid.loaded") {
    checkError(
      ConfigValue.loaded(ConfigKey("key"), "abc").as[Json],
      "Key with value abc cannot be parsed as json"
    )
  }

  test("jsonConfigDecoder.invalid.loaded.redacted") {
    checkError(
      ConfigValue.loaded(ConfigKey("key"), "abc").as[Json].redacted,
      "Key cannot be parsed as json"
    )
  }

  test("jsonConfigDecoder.typeName") {
    assertEquals(env("A").as[Json].fields.toList.map(_.typeName), List(Some("Json")))
  }

  test("secretDecoder") {
    default("123")
      .as[Secret[Json]]
      .load[IO]
      .map(_.value.asNumber.flatMap(_.toInt).contains(123))
      .assert
  }

  test("secretEncoder") {
    assert(Secret(123).asJson.asNumber.flatMap(_.toInt).contains(123))
  }

  def checkError[A](value: ConfigValue[IO, A], message: String): IO[Unit] =
    value
      .attempt[IO]
      .flatMap {
        case Left(error) =>
          val exists =
            error.messages.exists(_.contains(message))

          val printHelpText =
            IO.println(
              s"""
              |Assertion could not find an error message containing:
              |
              |  $message
              |
              |The available error messages were:
              |
              |${error.messages.map("  " ++ _).toList.mkString("\n")}
             """.stripMargin.trim
            ).unlessA(exists)

          val assertion =
            IO(assert(exists))

          printHelpText >> assertion
        case Right(a) =>
          IO(fail(s"expected error, got $a"))
      }
}
