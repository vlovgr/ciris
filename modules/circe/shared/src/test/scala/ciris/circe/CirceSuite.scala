/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris.circe

import cats.effect.IO
import ciris._
import io.circe.Json
import io.circe.syntax._
import org.scalacheck.Arbitrary.arbitrary
import org.scalacheck.Gen
import weaver.Expectations
import weaver.SimpleIOSuite
import weaver.scalacheck.Checkers

object CirceSuite extends SimpleIOSuite with Checkers {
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

  test("jsonConfigDecoder.roundTrip") {
    val codec = jsonConfigDecoder.asInstanceOf[ConfigCodec[String, Json]]
    forall(jsonGen) { json =>
      expect.same(Right(json), codec.decode(None, codec.encode(json)))
    }
  }

  pureTest("jsonConfigDecoder.default") {
    val json = Json.obj("port" -> 9000.asJson, "hosts" -> List("a", "b").asJson)
    val value = env("API").as[Json].default(json)
    expect.eql(
      List("""{"port":9000,"hosts":["a","b"]}"""),
      value.fields.toList.flatMap(_.defaults.flatMap(_.value))
    )
  }

  pureTest("circeConfigCodec") {
    val codec = circeConfigCodec[List[Int]]("List[Int]")
    expect.eql("[80,443]", codec.encode(List(80, 443))) and
      expect.same(Right(List(80, 443)), codec.decode(None, codec.encode(List(80, 443)))) and
      expect.eql(Some("List[Int]"), codec.typeName)
  }

  test("circeConfigDecoder.success") {
    default("123").as[Int](circeConfigDecoder("Int")).load[IO].map(expect.eql(123, _))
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

  pureTest("circeConfigDecoder.typeName") {
    val fields = env("A").as[Int](circeConfigDecoder("Int")).fields
    expect.eql(List(Some("Int")), fields.toList.map(_.typeName))
  }

  test("jsonConfigDecoder.success") {
    default("123")
      .as[Json]
      .load[IO]
      .map(json => expect(json.asNumber.flatMap(_.toInt).contains(123)))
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

  pureTest("jsonConfigDecoder.typeName") {
    expect.eql(List(Some("Json")), env("A").as[Json].fields.toList.map(_.typeName))
  }

  test("secretDecoder") {
    default("123")
      .as[Secret[Json]]
      .load[IO]
      .map(secret => expect(secret.value.asNumber.flatMap(_.toInt).contains(123)))
  }

  pureTest("secretEncoder") {
    expect(Secret(123).asJson.asNumber.flatMap(_.toInt).contains(123))
  }

  def checkError[A](value: ConfigValue[IO, A], message: String): IO[Expectations] =
    value
      .attempt[IO]
      .map {
        case Left(error) =>
          expect(
            error.messages.exists(_.contains(message)),
            s"""|Assertion could not find an error message containing:
                |
                |  $message
                |
                |The available error messages were:
                |
                |${error.messages.map("  " ++ _).toList.mkString("\n")}""".stripMargin
          )
        case Right(a) =>
          failure(s"expected error, got $a")
      }
}
