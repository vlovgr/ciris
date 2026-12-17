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
import munit.FunSuite

final class ConfigNodeSpec extends FunSuite {
  val key: ConfigKey = ConfigKey("key")
  val key2: ConfigKey = ConfigKey("key2")
  val key3: ConfigKey = ConfigKey("key3")

  val loaded: ConfigValue[Effect, String] = ConfigValue.loaded(key, "value")
  val loaded2: ConfigValue[Effect, String] = ConfigValue.loaded(key2, "value2")
  val loaded3: ConfigValue[Effect, String] = ConfigValue.loaded(key3, "value3")

  def par[A](value: ConfigValue[Effect, A]): ConfigValue.Par[Effect, A] =
    ConfigValue.Par[Effect, A](value)

  val inverse: String => String = _.trim

  def checkIMap(node: ConfigNode, value: Any, expected: (Any, ConfigNode)): Unit =
    node match {
      case IMap(inverse, node) => assertEquals((inverse(value), node), expected)
      case node                => fail(s"Expected IMap, got $node")
    }

  test("ConfigValue.async") {
    val value = ConfigValue.async[IO, String] { callback =>
      IO(callback(Right(loaded.covary[IO]))).as(Option.empty[IO[Unit]])
    }

    assertEquals(value.node, Unknown)
  }

  test("ConfigValue.async_") {
    val value = ConfigValue.async_[IO, String](_(Right(loaded.covary[IO])))
    assertEquals(value.node, Unknown)
  }

  test("ConfigValue.blocking") {
    assertEquals(ConfigValue.blocking(loaded).node, Unknown)
  }

  test("ConfigValue.default") {
    assertEquals(ConfigValue.default("value").node, Constant("value"))
  }

  test("ConfigValue.eval") {
    assertEquals(ConfigValue.eval(IO.pure(loaded.covary[IO])).node, Unknown)
  }

  test("ConfigValue.failed") {
    assertEquals(ConfigValue.failed[String](ConfigError("error")).node, Failed)
  }

  test("ConfigValue.loaded") {
    assertEquals(loaded.node, Key(key, None))
  }

  test("ConfigValue.missing") {
    assertEquals(ConfigValue.missing[String](key).node, Key(key, None))
  }

  test("ConfigValue.missing.description") {
    assertEquals(ConfigValue.missing[String]("key").node, Key(key, None))
  }

  test("ConfigValue.resource") {
    val value = ConfigValue.resource(Resource.pure[IO, ConfigValue[IO, String]](loaded))
    assertEquals(value.node, Unknown)
  }

  test("ConfigValue.source") {
    assertEquals(ConfigValue.source(key2)(ConfigValue.suspend(loaded)).node, Key(key2, None))
  }

  test("ConfigValue.source.typeName") {
    val value = ConfigValue.source(key2, "Port")(ConfigValue.suspend(loaded))
    assertEquals(value.node, Key(key2, Some("Port")))
  }

  test("ConfigValue.suspend") {
    assertEquals(ConfigValue.suspend(loaded).node, Unknown)
  }

  test("ConfigValue#alt") {
    assertEquals(loaded.alt(loaded2).node, Alt(List(Key(key, None), Key(key2, None))))
  }

  test("ConfigValue#alt.flatten") {
    val expected = Alt(List(Key(key, None), Key(key2, None), Key(key3, None)))
    assertEquals(loaded.alt(loaded2).alt(loaded3).node, expected)
    assertEquals(loaded.alt(loaded2.alt(loaded3)).node, expected)
  }

  test("ConfigValue#as") {
    val expected = As(ConfigDecoder.stringIntConfigDecoder, Key(key, None))
    assertEquals(loaded.as[Int].node, expected)
  }

  test("ConfigValue#base64") {
    loaded.base64.node match {
      case As(_, As(_, As(_, Key(`key`, None)))) => ()
      case node                                  => fail(s"unexpected node $node")
    }
  }

  test("ConfigValue#cases") {
    val value = loaded.cases(List("a", "b")) {
      case "a" => loaded2
      case _   => loaded3
    }

    val expected = Cases(Key(key, None), List(("a", Key(key2, None)), ("b", Key(key3, None))))
    assertEquals(value.node, expected)
  }

  test("ConfigValue#cases.empty") {
    assertEquals(loaded.cases(Nil)(_ => loaded2).node, Cases(Key(key, None), Nil))
  }

  test("ConfigValue#covary") {
    assertEquals(loaded.covary[IO].node, Key(key, None))
  }

  test("ConfigValue#default") {
    assertEquals(loaded.default("default").node, Default("default", Key(key, None)))
  }

  test("ConfigValue#describe") {
    val expected = ConfigNode.Described("description", Key(key, None))
    assertEquals(loaded.describe("description").node, expected)
  }

  test("ConfigValue#evalFlatMap") {
    val value = loaded.evalFlatMap(_ => IO.pure(loaded2.covary[IO]))
    assertEquals(value.node, Dynamic(Mapped(Key(key, None))))
  }

  test("ConfigValue#evalMap") {
    assertEquals(loaded.evalMap(IO.pure).node, Mapped(Key(key, None)))
  }

  test("ConfigValue#evalImap") {
    val value = loaded.evalImap(IO.pure)(inverse)
    assertEquals(value.node, ConfigNode.imap(inverse, Key(key, None)))
  }

  test("ConfigValue#evalTap") {
    assertEquals(loaded.evalTap(_ => IO.unit).node, Key(key, None))
  }

  test("ConfigValue#evalAttemptTap") {
    assertEquals(loaded.evalAttemptTap(_ => IO.unit).node, Key(key, None))
  }

  test("ConfigValue#flatMap") {
    assertEquals(loaded.flatMap(_ => loaded2).node, Dynamic(Key(key, None)))
  }

  test("ConfigValue#ifS") {
    val value = loaded.as[Boolean].ifS(loaded2, loaded3)
    val condition = As(ConfigDecoder.stringBooleanConfigDecoder, Key(key, None))
    val expected = Cases(condition, List((true, Key(key2, None)), (false, Key(key3, None))))
    assertEquals(value.node, expected)
  }

  test("ConfigValue#imap") {
    assertEquals(loaded.imap(identity)(inverse).node, ConfigNode.imap(inverse, Key(key, None)))
  }

  test("ConfigValue#map") {
    assertEquals(loaded.map(_.length).node, Mapped(Key(key, None)))
  }

  test("ConfigValue#option") {
    assertEquals(loaded.option.node, Optional(Key(key, None)))
  }

  test("ConfigValue#or") {
    assertEquals(loaded.or(loaded2).node, Or(List(Key(key, None), Key(key2, None))))
  }

  test("ConfigValue#or.flatten") {
    val expected = Or(List(Key(key, None), Key(key2, None), Key(key3, None)))
    assertEquals(loaded.or(loaded2).or(loaded3).node, expected)
    assertEquals(loaded.or(loaded2.or(loaded3)).node, expected)
  }

  test("ConfigValue#or.default") {
    val expected = Or(List(Key(key, None), Constant("default")))
    assertEquals(loaded.or(default("default")).node, expected)
  }

  test("ConfigValue#redacted") {
    assertEquals(loaded.redacted.node, ConfigNode.Secret(Key(key, None)))
  }

  test("ConfigValue#secret") {
    assertEquals(loaded.secret.node, ConfigNode.Secret(Key(key, None)))
  }

  test("ConfigValue#select") {
    val value = loaded.map(_.asLeft[String]).select(loaded2.map(a => (b: String) => a ++ b))
    assertEquals(value.node, Select(Mapped(Key(key, None)), Mapped(Key(key2, None))))
  }

  test("ConfigValue#useOnceSecret") {
    assertEquals(
      loaded.map(_.toCharArray).useOnceSecret.node,
      ConfigNode.Secret(Mapped(Key(key, None)))
    )
  }

  test("ConfigValue#whenS") {
    val value = loaded.as[Boolean].whenS(loaded2)
    val condition = As(ConfigDecoder.stringBooleanConfigDecoder, Key(key, None))
    val expected = Cases(condition, List((true, Mapped(Key(key2, None))), (false, Constant(None))))
    assertEquals(value.node, expected)
  }

  test("ConfigValue#combinators") {
    val value = loaded.as[Int].default(1).secret
    val expected =
      ConfigNode.Secret(Default(1, As(ConfigDecoder.stringIntConfigDecoder, Key(key, None))))
    assertEquals(value.node, expected)
  }

  test("env") {
    assertEquals(env("API_KEY").node, Key(ConfigKey.env("API_KEY"), Some("String")))
  }

  test("prop") {
    assertEquals(prop("api.key").node, Key(ConfigKey.prop("api.key"), Some("String")))
  }

  test("FlatMap.ap") {
    val ff = loaded.map(a => (b: String) => a ++ b)
    val value = FlatMap[ConfigValue[Effect, *]].ap(ff)(loaded2)
    assertEquals(value.node, Product(List(Mapped(Key(key, None)), Key(key2, None))))
  }

  test("FlatMap.ap2") {
    val ff = ConfigValue.default((a: String, b: String) => a ++ b)
    val value = FlatMap[ConfigValue[Effect, *]].ap2(ff)(loaded, loaded2)
    assertEquals(value.node, Product(List(ff.node, Key(key, None), Key(key2, None))))
  }

  test("FlatMap.ifM") {
    val value = loaded.as[Boolean].ifM(loaded2, loaded3)
    val condition = As(ConfigDecoder.stringBooleanConfigDecoder, Key(key, None))
    val expected = Cases(condition, List((true, Key(key2, None)), (false, Key(key3, None))))
    assertEquals(value.node, expected)
  }

  test("FlatMap.imap") {
    val value = FlatMap[ConfigValue[Effect, *]].imap(loaded)(identity)(inverse)
    assertEquals(value.node, ConfigNode.imap(inverse, Key(key, None)))
  }

  test("FlatMap.imapN") {
    val value = (loaded, loaded2).imapN(_ ++ _)(s => (s, s))
    checkIMap(value.node, "a", (("a", "a"), Tupled(Key(key, None), Key(key2, None))))
  }

  test("FlatMap.map2") {
    val value = loaded.map2(loaded2)(_ ++ _)
    assertEquals(value.node, Mapped(Tupled(Key(key, None), Key(key2, None))))
  }

  test("FlatMap.product") {
    val value = FlatMap[ConfigValue[Effect, *]].product(loaded, loaded2)
    assertEquals(value.node, Tupled(Key(key, None), Key(key2, None)))
  }

  test("FlatMap.productL") {
    assertEquals((loaded <* loaded2).node, Product(List(Key(key, None), Key(key2, None))))
  }

  test("FlatMap.productR") {
    assertEquals((loaded *> loaded2).node, Product(List(Key(key, None), Key(key2, None))))
  }

  test("FlatMap.productR.flatten") {
    val expected = Product(List(Key(key, None), Key(key2, None), Key(key3, None)))
    assertEquals((loaded *> loaded2 *> loaded3).node, expected)
  }

  test("FlatMap.mapN") {
    val value = (loaded, loaded2).mapN(_ ++ _)
    assertEquals(value.node, Mapped(Tupled(Key(key, None), Key(key2, None))))
  }

  test("FlatMap.flatMap") {
    assertEquals((loaded >> loaded2).node, Dynamic(Key(key, None)))
  }

  test("Par.ap") {
    val ff = par(loaded.map(a => (b: String) => a ++ b))
    val value = Apply[ConfigValue.Par[Effect, *]].ap(ff)(par(loaded2))
    assertEquals(value.unwrap.node, Product(List(Mapped(Key(key, None)), Key(key2, None))))
  }

  test("Par.product") {
    val value = Apply[ConfigValue.Par[Effect, *]].product(par(loaded), par(loaded2))
    assertEquals(value.unwrap.node, Tupled(Key(key, None), Key(key2, None)))
  }

  test("Par.imap") {
    val value = Apply[ConfigValue.Par[Effect, *]].imap(par(loaded))(identity)(inverse)
    assertEquals(value.unwrap.node, ConfigNode.imap(inverse, Key(key, None)))
  }

  test("Par.parImapN") {
    val value = (loaded, loaded2).parImapN(_ ++ _)(s => (s, s))
    checkIMap(value.node, "a", (("a", "a"), Tupled(Key(key, None), Key(key2, None))))
  }

  test("Par.parImapN.3") {
    val value = (loaded, loaded2, loaded3).parImapN(_ ++ _ ++ _)(s => (s, s, s))
    val expected = Tupled(Key(key, None), Tupled(Key(key2, None), Key(key3, None)))
    checkIMap(value.node, "a", (("a", ("a", "a")), expected))
  }

  test("Par.parMapN") {
    val value = (loaded, loaded2).parMapN(_ ++ _)
    assertEquals(value.node, Mapped(Tupled(Key(key, None), Key(key2, None))))
  }

  test("Par.parMapN.3") {
    val value = (loaded, loaded2, loaded3).parMapN(_ ++ _ ++ _)
    assertEquals(
      value.node,
      Mapped(Tupled(Key(key, None), Tupled(Key(key2, None), Key(key3, None))))
    )
  }

  test("Par.parTupled") {
    val value = (loaded, loaded2).parTupled
    assertEquals(value.node, Mapped(Tupled(Key(key, None), Key(key2, None))))
  }
}
