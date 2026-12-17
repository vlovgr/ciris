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
import munit.{CatsEffectSuite, ScalaCheckEffectSuite}
import org.scalacheck.Arbitrary.arbitrary
import org.scalacheck.Gen
import org.scalacheck.Prop.forAll

final class CirceYamlSpec extends CatsEffectSuite with ScalaCheckEffectSuite {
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

  property("yamlConfigDecoder.roundTrip") {
    val codec = yamlConfigDecoder.asInstanceOf[ConfigCodec[String, Json]]
    forAll(jsonGen) { json =>
      assertEquals(codec.decode(None, codec.encode(json)), Right(json))
    }
  }

  test("yamlConfigDecoder.default") {
    val json = Json.obj("port" -> 9000.asJson, "hosts" -> List("a", "b").asJson)
    val value = env("API").as[Json].default(json)
    assertEquals(
      value.fields.toList.map(_.defaultValue),
      List(Some("""{"port":9000,"hosts":["a","b"]}"""))
    )
  }

  test("circeYamlConfigCodec") {
    val codec = circeYamlConfigCodec[List[Int]]("List[Int]")
    assertEquals(codec.encode(List(80, 443)), "[80,443]")
    assertEquals(codec.decode(None, codec.encode(List(80, 443))), Right(List(80, 443)))
    assertEquals(codec.typeName, Some("List[Int]"))
  }

  test("circeYamlConfigDecoder.success") {
    default("123")
      .as[Int](circeYamlConfigDecoder("Int"))
      .load[IO]
      .assertEquals(123)
  }

  test("circeYamlConfigDecoder.success.noquotes") {
    default("abc")
      .as[String](circeYamlConfigDecoder("String"))
      .load[IO]
      .assertEquals("abc")
  }

  test("circeYamlConfigDecoder.success.quotes") {
    default("\"abc\"")
      .as[String](circeYamlConfigDecoder("String"))
      .load[IO]
      .assertEquals("abc")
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

  test("circeYamlConfigDecoder.typeName") {
    val fields = env("A").as[Int](circeYamlConfigDecoder("Int")).fields
    assertEquals(fields.toList.map(_.typeName), List(Some("Int")))
  }

  test("yamlConfigDecoder.success") {
    default("123")
      .as[Json]
      .load[IO]
      .map(_.asNumber.flatMap(_.toInt).contains(123))
      .assert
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

  test("yamlConfigDecoder.typeName") {
    assertEquals(env("A").as[Json].fields.toList.map(_.typeName), List(Some("Yaml")))
  }

  def checkError[A](value: ConfigValue[IO, A], message: String) =
    value
      .attempt[IO]
      .flatMap {
        case Left(error) =>
          IO(
            assert(
              error.messages === Chain.one(message),
              s"Got messages:\n\n${error.messages}\n\nExpected message:\n\n$message"
            )
          )
        case Right(a) => IO(fail(s"expected error, got $a"))
      }

  def checkErrorPrefix[A](value: ConfigValue[IO, A], prefix: String) =
    value
      .attempt[IO]
      .flatMap {
        case Left(error) =>
          IO(
            assert(
              error.messages.size == 1 && error.messages.forall(_.startsWith(prefix)),
              s"Got messages:\n\n${error.messages}\n\nExpected message starting with:\n\n$prefix"
            )
          )
        case Right(a) => IO(fail(s"expected error, got $a"))
      }
}
