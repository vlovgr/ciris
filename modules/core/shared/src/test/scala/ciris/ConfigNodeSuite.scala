/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import cats.Apply
import cats.FlatMap
import cats.effect.IO
import cats.effect.kernel.Resource
import cats.syntax.all._
import ciris.ConfigNode.{Alt, As, Cases, Constant, Default, Dynamic, Failed, IMap, Key, Mapped}
import ciris.ConfigNode.{Optional, Or, Product, Select, Tupled, Unknown}
import weaver.Expectations
import weaver.FunSuite

object ConfigNodeSuite extends FunSuite {
  val key: ConfigKey = ConfigKey("key")
  val key2: ConfigKey = ConfigKey("key2")
  val key3: ConfigKey = ConfigKey("key3")

  val loaded: ConfigValue[Effect, String] = ConfigValue.loaded(key, "value")
  val loaded2: ConfigValue[Effect, String] = ConfigValue.loaded(key2, "value2")
  val loaded3: ConfigValue[Effect, String] = ConfigValue.loaded(key3, "value3")

  def par[A](value: ConfigValue[Effect, A]): ConfigValue.Par[Effect, A] =
    ConfigValue.Par[Effect, A](value)

  val inverse: String => String = _.trim

  def checkIMap(node: ConfigNode, value: Any, expected: (Any, ConfigNode)): Expectations =
    matches(node) { case IMap(inverse, node) =>
      expect.same(expected, (inverse(value), node))
    }

  test("ConfigValue.async") {
    val value = ConfigValue.async[IO, String] { callback =>
      IO(callback(Right(loaded.covary[IO]))).as(Option.empty[IO[Unit]])
    }

    expect.same(Unknown, value.node)
  }

  test("ConfigValue.async_") {
    val value = ConfigValue.async_[IO, String](_(Right(loaded.covary[IO])))
    expect.same(Unknown, value.node)
  }

  test("ConfigValue.blocking") {
    expect.same(Unknown, ConfigValue.blocking(loaded).node)
  }

  test("ConfigValue.default") {
    expect.same(Constant("value"), ConfigValue.default("value").node)
  }

  test("ConfigValue.eval") {
    expect.same(Unknown, ConfigValue.eval(IO.pure(loaded.covary[IO])).node)
  }

  test("ConfigValue.failed") {
    expect.same(Failed, ConfigValue.failed[String](ConfigError("error")).node)
  }

  test("ConfigValue.loaded") {
    expect.same(Key(key, None), loaded.node)
  }

  test("ConfigValue.missing") {
    expect.same(Key(key, None), ConfigValue.missing[String](key).node)
  }

  test("ConfigValue.missing.description") {
    expect.same(Key(key, None), ConfigValue.missing[String]("key").node)
  }

  test("ConfigValue.resource") {
    val value = ConfigValue.resource(Resource.pure[IO, ConfigValue[IO, String]](loaded))
    expect.same(Unknown, value.node)
  }

  test("ConfigValue.source") {
    expect.same(Key(key2, None), ConfigValue.source(key2)(ConfigValue.suspend(loaded)).node)
  }

  test("ConfigValue.source.typeName") {
    val value = ConfigValue.source(key2, "Port")(ConfigValue.suspend(loaded))
    expect.same(Key(key2, Some("Port")), value.node)
  }

  test("ConfigValue.suspend") {
    expect.same(Unknown, ConfigValue.suspend(loaded).node)
  }

  test("ConfigValue#alt") {
    expect.same(Alt(List(Key(key, None), Key(key2, None))), loaded.alt(loaded2).node)
  }

  test("ConfigValue#alt.flatten") {
    val expected = Alt(List(Key(key, None), Key(key2, None), Key(key3, None)))
    expect.same(expected, loaded.alt(loaded2).alt(loaded3).node) and
      expect.same(expected, loaded.alt(loaded2.alt(loaded3)).node)
  }

  test("ConfigValue#as") {
    val expected = As(ConfigDecoder.stringIntConfigDecoder, Key(key, None))
    expect.same(expected, loaded.as[Int].node)
  }

  test("ConfigValue#base64") {
    matches(loaded.base64.node) { case As(_, As(_, As(_, Key(`key`, None)))) =>
      success
    }
  }

  test("ConfigValue#cases") {
    val value = loaded.cases(List("a", "b")) {
      case "a" => loaded2
      case _   => loaded3
    }

    val expected = Cases(Key(key, None), List(("a", Key(key2, None)), ("b", Key(key3, None))))
    expect.same(expected, value.node)
  }

  test("ConfigValue#cases.empty") {
    expect.same(Cases(Key(key, None), Nil), loaded.cases(Nil)(_ => loaded2).node)
  }

  test("ConfigValue#covary") {
    expect.same(Key(key, None), loaded.covary[IO].node)
  }

  test("ConfigValue#default") {
    expect.same(Default("default", Key(key, None)), loaded.default("default").node)
  }

  test("ConfigValue#describe") {
    val expected = ConfigNode.Described("description", Key(key, None))
    expect.same(expected, loaded.describe("description").node)
  }

  test("ConfigValue#evalFlatMap") {
    val value = loaded.evalFlatMap(_ => IO.pure(loaded2.covary[IO]))
    expect.same(Dynamic(Mapped(Key(key, None))), value.node)
  }

  test("ConfigValue#evalMap") {
    expect.same(Mapped(Key(key, None)), loaded.evalMap(IO.pure).node)
  }

  test("ConfigValue#evalImap") {
    val value = loaded.evalImap(IO.pure)(inverse)
    expect.same(ConfigNode.imap(inverse, Key(key, None)), value.node)
  }

  test("ConfigValue#evalTap") {
    expect.same(Key(key, None), loaded.evalTap(_ => IO.unit).node)
  }

  test("ConfigValue#evalAttemptTap") {
    expect.same(Key(key, None), loaded.evalAttemptTap(_ => IO.unit).node)
  }

  test("ConfigValue#flatMap") {
    expect.same(Dynamic(Key(key, None)), loaded.flatMap(_ => loaded2).node)
  }

  test("ConfigValue#ifS") {
    val value = loaded.as[Boolean].ifS(loaded2, loaded3)
    val condition = As(ConfigDecoder.stringBooleanConfigDecoder, Key(key, None))
    val expected = Cases(condition, List((true, Key(key2, None)), (false, Key(key3, None))))
    expect.same(expected, value.node)
  }

  test("ConfigValue#imap") {
    expect.same(ConfigNode.imap(inverse, Key(key, None)), loaded.imap(identity)(inverse).node)
  }

  test("ConfigValue#map") {
    expect.same(Mapped(Key(key, None)), loaded.map(_.length).node)
  }

  test("ConfigValue#option") {
    expect.same(Optional(Key(key, None)), loaded.option.node)
  }

  test("ConfigValue#or") {
    expect.same(Or(List(Key(key, None), Key(key2, None))), loaded.or(loaded2).node)
  }

  test("ConfigValue#or.flatten") {
    val expected = Or(List(Key(key, None), Key(key2, None), Key(key3, None)))
    expect.same(expected, loaded.or(loaded2).or(loaded3).node) and
      expect.same(expected, loaded.or(loaded2.or(loaded3)).node)
  }

  test("ConfigValue#or.default") {
    val expected = Or(List(Key(key, None), Constant("default")))
    expect.same(expected, loaded.or(default("default")).node)
  }

  test("ConfigValue#redacted") {
    expect.same(ConfigNode.Secret(Key(key, None)), loaded.redacted.node)
  }

  test("ConfigValue#secret") {
    expect.same(ConfigNode.Secret(Key(key, None)), loaded.secret.node)
  }

  test("ConfigValue#select") {
    val value = loaded.map(_.asLeft[String]).select(loaded2.map(a => (b: String) => a ++ b))
    expect.same(Select(Mapped(Key(key, None)), Mapped(Key(key2, None))), value.node)
  }

  test("ConfigValue#useOnceSecret") {
    expect.same(
      ConfigNode.Secret(Mapped(Key(key, None))),
      loaded.map(_.toCharArray).useOnceSecret.node
    )
  }

  test("ConfigValue#whenS") {
    val value = loaded.as[Boolean].whenS(loaded2)
    val condition = As(ConfigDecoder.stringBooleanConfigDecoder, Key(key, None))
    val expected = Cases(condition, List((true, Mapped(Key(key2, None))), (false, Constant(None))))
    expect.same(expected, value.node)
  }

  test("ConfigValue#combinators") {
    val value = loaded.as[Int].default(1).secret
    val expected =
      ConfigNode.Secret(Default(1, As(ConfigDecoder.stringIntConfigDecoder, Key(key, None))))
    expect.same(expected, value.node)
  }

  test("env") {
    expect.same(Key(ConfigKey.env("API_KEY"), Some("String")), env("API_KEY").node)
  }

  test("prop") {
    expect.same(Key(ConfigKey.prop("api.key"), Some("String")), prop("api.key").node)
  }

  test("FlatMap.ap") {
    val ff = loaded.map(a => (b: String) => a ++ b)
    val value = FlatMap[ConfigValue[Effect, *]].ap(ff)(loaded2)
    expect.same(
      Product(List(Mapped(Key(key, None)), Key(key2, None)), sequential = true),
      value.node
    )
  }

  test("FlatMap.ap2") {
    val ff = ConfigValue.default((a: String, b: String) => a ++ b)
    val value = FlatMap[ConfigValue[Effect, *]].ap2(ff)(loaded, loaded2)
    expect.same(
      Product(List(Key(key, None), Key(key2, None), ff.node), sequential = true),
      value.node
    )
  }

  test("FlatMap.ifM") {
    val value = loaded.as[Boolean].ifM(loaded2, loaded3)
    val condition = As(ConfigDecoder.stringBooleanConfigDecoder, Key(key, None))
    val expected = Cases(condition, List((true, Key(key2, None)), (false, Key(key3, None))))
    expect.same(expected, value.node)
  }

  test("FlatMap.imap") {
    val value = FlatMap[ConfigValue[Effect, *]].imap(loaded)(identity)(inverse)
    expect.same(ConfigNode.imap(inverse, Key(key, None)), value.node)
  }

  test("FlatMap.imapN") {
    val value = (loaded, loaded2).imapN(_ ++ _)(s => (s, s))
    checkIMap(
      value.node,
      "a",
      (("a", "a"), Tupled(Key(key, None), Key(key2, None), sequential = true))
    )
  }

  test("FlatMap.map2") {
    val value = loaded.map2(loaded2)(_ ++ _)
    expect.same(Mapped(Tupled(Key(key, None), Key(key2, None), sequential = true)), value.node)
  }

  test("FlatMap.product") {
    val value = FlatMap[ConfigValue[Effect, *]].product(loaded, loaded2)
    expect.same(Tupled(Key(key, None), Key(key2, None), sequential = true), value.node)
  }

  test("FlatMap.productL") {
    expect.same(
      Product(List(Key(key, None), Key(key2, None)), sequential = true),
      (loaded <* loaded2).node
    )
  }

  test("FlatMap.productR") {
    expect.same(
      Product(List(Key(key, None), Key(key2, None)), sequential = true),
      (loaded *> loaded2).node
    )
  }

  test("FlatMap.productR.flatten") {
    val expected =
      Product(List(Key(key, None), Key(key2, None), Key(key3, None)), sequential = true)
    expect.same(expected, (loaded *> loaded2 *> loaded3).node)
  }

  test("FlatMap.mapN") {
    val value = (loaded, loaded2).mapN(_ ++ _)
    expect.same(Mapped(Tupled(Key(key, None), Key(key2, None), sequential = true)), value.node)
  }

  test("FlatMap.flatMap") {
    expect.same(Dynamic(Key(key, None)), (loaded >> loaded2).node)
  }

  test("Par.ap") {
    val ff = par(loaded.map(a => (b: String) => a ++ b))
    val value = Apply[ConfigValue.Par[Effect, *]].ap(ff)(par(loaded2))
    expect.same(
      Product(List(Mapped(Key(key, None)), Key(key2, None)), sequential = false),
      value.unwrap.node
    )
  }

  test("Par.ap.sequential") {
    val ff = par(loaded.map(a => (b: String) => a ++ b))
    val value = Apply[ConfigValue.Par[Effect, *]].ap(ff)(par(loaded2 *> loaded3))
    val productR = Product(List(Key(key2, None), Key(key3, None)), sequential = true)
    val expected = Product(List(Mapped(Key(key, None)), productR), sequential = false)
    expect.same(expected, value.unwrap.node)
  }

  test("Par.product") {
    val value = Apply[ConfigValue.Par[Effect, *]].product(par(loaded), par(loaded2))
    expect.same(Tupled(Key(key, None), Key(key2, None), sequential = false), value.unwrap.node)
  }

  test("Par.imap") {
    val value = Apply[ConfigValue.Par[Effect, *]].imap(par(loaded))(identity)(inverse)
    expect.same(ConfigNode.imap(inverse, Key(key, None)), value.unwrap.node)
  }

  test("Par.parImapN") {
    val value = (loaded, loaded2).parImapN(_ ++ _)(s => (s, s))
    checkIMap(
      value.node,
      "a",
      (("a", "a"), Tupled(Key(key, None), Key(key2, None), sequential = false))
    )
  }

  test("Par.parImapN.3") {
    val value = (loaded, loaded2, loaded3).parImapN(_ ++ _ ++ _)(s => (s, s, s))
    val expected = Tupled(
      Key(key, None),
      Tupled(Key(key2, None), Key(key3, None), sequential = false),
      sequential = false
    )
    checkIMap(value.node, "a", (("a", ("a", "a")), expected))
  }

  test("Par.parMapN") {
    val value = (loaded, loaded2).parMapN(_ ++ _)
    expect.same(Mapped(Tupled(Key(key, None), Key(key2, None), sequential = false)), value.node)
  }

  test("Par.parMapN.3") {
    val value = (loaded, loaded2, loaded3).parMapN(_ ++ _ ++ _)
    expect.same(
      Mapped(
        Tupled(
          Key(key, None),
          Tupled(Key(key2, None), Key(key3, None), sequential = false),
          sequential = false
        )
      ),
      value.node
    )
  }

  test("Par.parTupled") {
    val value = (loaded, loaded2).parTupled
    expect.same(Mapped(Tupled(Key(key, None), Key(key2, None), sequential = false)), value.node)
  }
}
