/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris.circe.yaml

import cats.data.Chain
import cats.effect.IO
import ciris._
import io.circe.Json
import io.circe.syntax._
import org.scalacheck.Arbitrary.arbitrary
import org.scalacheck.Gen
import weaver.Expectations
import weaver.SimpleIOSuite
import weaver.scalacheck.Checkers

object CirceYamlSuite extends SimpleIOSuite with Checkers {
  val jsonGen: Gen[Json] = {
    val leaf =
      Gen.oneOf(
        Gen.const(Json.Null),
        arbitrary[Boolean].map(Json.fromBoolean),
        arbitrary[Long].map(Json.fromLong),
        arbitrary[Double].map(Json.fromDoubleOrNull),
        Gen.asciiPrintableStr.map(Json.fromString)
      )

    Gen.oneOf(
      leaf,
      Gen.listOf(leaf).map(Json.fromValues),
      Gen.listOf(Gen.zip(Gen.asciiPrintableStr, leaf)).map(Json.fromFields)
    )
  }

  test("yamlConfigDecoder.roundTrip") {
    val codec = yamlConfigDecoder.asInstanceOf[ConfigCodec[String, Json]]
    forall(jsonGen) { json =>
      expect.same(Right(json), codec.decode(None, codec.encode(json)))
    }
  }

  pureTest("yamlConfigDecoder.default") {
    val json = Json.obj("port" -> 9000.asJson, "hosts" -> List("a", "b").asJson)
    val value = env("API").as[Json].default(json)
    expect.eql(
      List("""{"port":9000,"hosts":["a","b"]}"""),
      value.fields.toList.flatMap(_.defaults.flatMap(_.value))
    )
  }

  pureTest("circeYamlConfigCodec") {
    val codec = circeYamlConfigCodec[List[Int]]("List[Int]")
    expect.eql("[80,443]", codec.encode(List(80, 443))) and
      expect.same(Right(List(80, 443)), codec.decode(None, codec.encode(List(80, 443)))) and
      expect.eql(Some("List[Int]"), codec.typeName)
  }

  test("circeYamlConfigDecoder.success") {
    default("123")
      .as[Int](circeYamlConfigDecoder("Int"))
      .load[IO]
      .map(expect.eql(123, _))
  }

  test("circeYamlConfigDecoder.success.noquotes") {
    default("abc")
      .as[String](circeYamlConfigDecoder("String"))
      .load[IO]
      .map(expect.eql("abc", _))
  }

  test("circeYamlConfigDecoder.success.quotes") {
    default("\"abc\"")
      .as[String](circeYamlConfigDecoder("String"))
      .load[IO]
      .map(expect.eql("abc", _))
  }

  test("circeYamlConfigDecoder.invalid.noquotes") {
    checkError(
      ConfigValue.default("abc").as[Int](circeYamlConfigDecoder("Int")),
      """Unable to decode json "abc" to Int: DecodingFailure at : Int"""
    )
  }

  test("circeYamlConfigDecoder.invalid") {
    checkError(
      ConfigValue.default("\"abc\"").as[Int](circeYamlConfigDecoder("Int")),
      """Unable to decode json "abc" to Int: DecodingFailure at : Int"""
    )
  }

  test("circeYamlConfigDecoder.invalid.redacted") {
    checkError(
      ConfigValue.default("\"abc\"").as[Int](circeYamlConfigDecoder("Int")).redacted,
      "Unable to decode json to Int"
    )
  }

  test("circeYamlConfigDecoder.invalid.loaded") {
    checkError(
      ConfigValue.loaded(ConfigKey("key"), "\"abc\"").as[Int](circeYamlConfigDecoder("Int")),
      """Key with json "abc" cannot be decoded to Int: DecodingFailure at : Int"""
    )
  }

  test("circeYamlConfigDecoder.invalid.loaded.redacted") {
    checkError(
      ConfigValue
        .loaded(ConfigKey("key"), "\"abc\"")
        .as[Int](circeYamlConfigDecoder("Int"))
        .redacted,
      "Key cannot be decoded to Int"
    )
  }

  pureTest("circeYamlConfigDecoder.typeName") {
    val fields = env("A").as[Int](circeYamlConfigDecoder("Int")).fields
    expect.eql(List(Some("Int")), fields.toList.map(_.typeName))
  }

  test("yamlConfigDecoder.success") {
    default("123")
      .as[Json]
      .load[IO]
      .map(json => expect(json.asNumber.flatMap(_.toInt).contains(123)))
  }

  test("yamlConfigDecoder.invalid") {
    checkErrorPrefix(
      ConfigValue.default("a: b: c").as[Json],
      "Unable to parse value a: b: c as yaml: "
    )
  }

  test("yamlConfigDecoder.invalid.redacted") {
    checkError(
      ConfigValue.default("a: b: c").as[Json].redacted,
      "Unable to parse value as yaml"
    )
  }

  test("yamlConfigDecoder.invalid.loaded") {
    checkErrorPrefix(
      ConfigValue.loaded(ConfigKey("key"), "a: b: c").as[Json],
      "Key with value a: b: c cannot be parsed as yaml: "
    )
  }

  test("yamlConfigDecoder.invalid.loaded.redacted") {
    checkError(
      ConfigValue.loaded(ConfigKey("key"), "a: b: c").as[Json].redacted,
      "Key cannot be parsed as yaml"
    )
  }

  pureTest("yamlConfigDecoder.typeName") {
    expect.eql(List(Some("Yaml")), env("A").as[Json].fields.toList.map(_.typeName))
  }

  def checkError[A](value: ConfigValue[IO, A], message: String): IO[Expectations] =
    value
      .attempt[IO]
      .map {
        case Left(error) => expect.eql(Chain.one(message), error.messages)
        case Right(a)    => failure(s"expected error, got $a")
      }

  def checkErrorPrefix[A](value: ConfigValue[IO, A], prefix: String): IO[Expectations] =
    value
      .attempt[IO]
      .map {
        case Left(error) =>
          expect(
            error.messages.size == 1 && error.messages.forall(_.startsWith(prefix)),
            s"Got messages:\n\n${error.messages}\n\nExpected message starting with:\n\n$prefix"
          )
        case Right(a) => failure(s"expected error, got $a")
      }
}
