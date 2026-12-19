/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import cats.Eq
import cats.Parallel
import cats.effect.IO
import cats.effect.Ref
import cats.effect.kernel.Resource
import cats.syntax.all._
import org.scalacheck.Arbitrary.arbitrary
import org.scalacheck.Gen
import java.util.Base64
import scala.util.Try
import weaver.Expectations
import weaver.SimpleIOSuite
import weaver.scalacheck.Checkers

object ConfigValueSuite extends SimpleIOSuite with Checkers with Generators {
  val defaultValue: String = "defaultValue"
  val defaultError: ConfigError = ConfigError.Empty
  val default: ConfigValue[Effect, String] = ConfigValue.default(defaultValue)

  val defaultValue2: String = "defaultValue2"
  val defaultKey2: ConfigKey = ConfigKey("defaultKey2")
  val defaultError2: ConfigError = ConfigError.Missing(defaultKey2)
  val default2: ConfigValue[Effect, String] =
    ConfigValue.missing(defaultKey2).default(defaultValue2)

  val failedErrorMessage: String = "failedErrorMessage"
  val failedError: ConfigError = ConfigError(failedErrorMessage)
  val failed: ConfigValue[Effect, String] = ConfigValue.failed(failedError)

  val failedErrorMessage2: String = "failedErrorMessage2"
  val failedError2: ConfigError = ConfigError(failedErrorMessage2)
  val failed2: ConfigValue[Effect, String] = ConfigValue.failed(failedError2)

  val loadedValue: String = "loadedValue"
  val loadedKey: ConfigKey = ConfigKey("loadedKey")
  val loadedError: ConfigError = ConfigError.Loaded
  val loaded: ConfigValue[Effect, String] = ConfigValue.loaded(loadedKey, loadedValue)

  val loadedValue2: String = "loadedValue2"
  val loadedKey2: ConfigKey = ConfigKey("loadedKey2")
  val loadedError2: ConfigError = ConfigError.Loaded
  val loaded2: ConfigValue[Effect, String] = ConfigValue.loaded(loadedKey2, loadedValue2)

  val missingKey: ConfigKey = ConfigKey("missingKey")
  val missingError: ConfigError = ConfigError.Missing(missingKey)
  val missing: ConfigValue[Effect, String] = ConfigValue.missing(missingKey)

  val missingKey2: ConfigKey = ConfigKey("missingKey2")
  val missingError2: ConfigError = ConfigError.Missing(missingKey2)
  val missing2: ConfigValue[Effect, String] = ConfigValue.missing(missingKey2)

  def failedWith[G[_], A](error: ConfigError): ConfigValue[G, A] =
    ConfigValue.failed(error)

  def loadedWith[G[_], A](error: ConfigError, key: Option[ConfigKey], value: A): ConfigValue[G, A] =
    ConfigValue.pure(ConfigEntry.Loaded(error, key, value))

  def defaultWith[G[_], A](error: ConfigError, value: A): ConfigValue[G, A] =
    ConfigValue.pure(ConfigEntry.Default(error, value))

  def check[A](
    actual: ConfigValue[IO, A],
    expected: ConfigValue[IO, A]
  )(implicit eq: Eq[A]): IO[Expectations] = {
    val actualEntry = actual.to[IO].use(IO.pure)
    val expectedEntry = expected.to[IO].use(IO.pure)

    (actualEntry, expectedEntry).mapN { case (actualEntry, expectedEntry) =>
      expect.eql(expectedEntry, actualEntry)
    }
  }

  def checkError[A](actual: ConfigValue[IO, A], expected: ConfigError): IO[Expectations] =
    actual.to[IO].use(IO.pure).map(entry => expect.eql(expected, entry.error))

  def checkAttempt[A](actual: ConfigValue[IO, A], expected: Either[ConfigError, A])(
    implicit eq: Eq[A]
  ): IO[Expectations] =
    actual.attempt.map(expect.eql(expected, _))

  def checkLoad[A](actual: ConfigValue[IO, A], expected: A)(
    implicit eq: Eq[A]
  ): IO[Expectations] =
    actual.load.map(expect.eql(expected, _))

  def checkLoadFail[A](actual: ConfigValue[IO, A]): IO[Expectations] =
    actual.load.attempt.map(result => expect(result.isLeft))

  def unexpected[A]: ConfigValue[IO, A] =
    ConfigValue.eval(IO.raiseError[ConfigValue[IO, A]](new IllegalStateException("unexpected")))

  val sequential
    : List[(String, ConfigValue[IO, String], ConfigValue[IO, String], ConfigValue[IO, String])] =
    List(
      ("default >> default", default, default2, defaultWith(defaultError2, defaultValue2)),
      ("default >> failed", default, failed, failed),
      ("default >> loaded", default, loaded, loaded),
      ("default >> missing", default, missing, missing),
      ("default2 >> loaded", default2, loaded, loadedWith(loadedError, None, loadedValue)),
      ("failed >> default", failed, default, failed),
      ("failed >> failed", failed, failed2, failed),
      ("failed >> loaded", failed, loaded, failed),
      ("failed >> missing", failed, missing, failed),
      (
        "loaded >> default",
        loaded,
        default,
        loadedWith(loadedError, Some(loadedKey), defaultValue)
      ),
      ("loaded >> default2", loaded, default2, loadedWith(loadedError, None, defaultValue2)),
      ("loaded >> failed", loaded, failed, failedWith(ConfigError.Loaded.and(failedError))),
      ("loaded >> loaded", loaded, loaded2, loadedWith(ConfigError.Loaded, None, loadedValue2)),
      ("loaded >> missing", loaded, missing, failedWith(ConfigError.Loaded.and(missingError))),
      ("missing >> default", missing, default, missing),
      ("missing >> failed", missing, failed, missing),
      ("missing >> loaded", missing, loaded, missing),
      ("missing >> missing", missing, missing2, missing)
    )

  test("ConfigValue.alt.loaded alt loaded") {
    check(loaded.alt(loaded2), loaded)
  }

  test("ConfigValue.alt.loaded alt failed") {
    check(loaded.alt(failed), loaded)
  }

  test("ConfigValue.alt.loaded alt missing") {
    check(loaded.alt(missing), loaded)
  }

  test("ConfigValue.alt.loaded alt default") {
    check(loaded.alt(default), loaded)
  }

  test("ConfigValue.alt.failed alt loaded") {
    check(failed.alt(loaded), failed)
  }

  test("ConfigValue.alt.failed alt failed") {
    check(failed.alt(failed2), failed)
  }

  test("ConfigValue.alt.failed alt missing") {
    check(failed.alt(missing), failed)
  }

  test("ConfigValue.alt.failed alt default") {
    check(failed.alt(default), failed)
  }

  test("ConfigValue.alt.missing alt loaded") {
    check(
      missing.alt(loaded),
      loadedWith(missingError.or(ConfigError.Loaded), Some(loadedKey), loadedValue)
    )
  }

  test("ConfigValue.alt.missing alt failed") {
    check(
      missing.alt(failed),
      failedWith[IO, String](missingError.or(failedError))
    )
  }

  test("ConfigValue.alt.missing alt missing") {
    check(
      missing.alt(missing2),
      failedWith[IO, String](missingError.or(missingError2))
    )
  }

  test("ConfigValue.alt.missing alt default") {
    check(
      missing.alt(default),
      defaultWith(missingError.or(defaultError), defaultValue)
    )
  }

  test("ConfigValue.alt.default alt loaded") {
    check(
      default.alt(loaded),
      loadedWith(defaultError.or(ConfigError.Loaded), Some(loadedKey), loadedValue)
    )
  }

  test("ConfigValue.alt.default alt failed") {
    check(
      default.alt(failed),
      failedWith[IO, String](defaultError.or(failedError))
    )
  }

  test("ConfigValue.alt.default alt missing") {
    check(
      default.alt(missing),
      defaultWith(defaultError.or(missingError), defaultValue)
    )
  }

  test("ConfigValue.alt.default alt default") {
    check(
      default.alt(default2),
      defaultWith(defaultError.or(defaultError2), defaultValue2)
    )
  }

  test("ConfigValue.alt.default alt partially loaded") {
    check(
      default.alt((loaded, missing).parMapN((_, b) => b)),
      defaultWith(defaultError.or(loadedError.and(missingError)), defaultValue)
    )
  }

  test("ConfigValue.alt.default alt partially failed") {
    check(
      default.alt((loaded, failed).parMapN((_, b) => b)),
      failedWith[IO, String](defaultError.or(loadedError.and(failedError)))
    )
  }

  test("ConfigValue.as.default success") {
    check(default.as[String], default)
  }

  test("ConfigValue.as.default error") {
    check(
      default.as[Int],
      failedWith[IO, Int](defaultError.or(ConfigError.decode("Int", None, defaultValue)))
    )
  }

  test("ConfigValue.as.failed success") {
    check(failed.as[String], failed)
  }

  test("ConfigValue.as.failed error") {
    check(failed.as[Int], failed.asInstanceOf[ConfigValue[IO, Int]])
  }

  test("ConfigValue.as.loaded success") {
    check(loaded.as[String], loaded)
  }

  test("ConfigValue.as.loaded error") {
    check(
      loaded.as[Int],
      failedWith[IO, Int](loadedError.or(ConfigError.decode("Int", Some(loadedKey), loadedValue)))
    )
  }

  test("ConfigValue.as.missing success") {
    check(missing.as[String], missing)
  }

  test("ConfigValue.as.missing error") {
    check(missing.as[Int], missing.asInstanceOf[ConfigValue[IO, Int]])
  }

  test("ConfigValue.async.default") {
    check(
      ConfigValue.async[IO, String] { cb => IO(cb(Right(default))).as(None) },
      default
    )
  }

  test("ConfigValue.async.error") {
    checkLoadFail {
      ConfigValue.async[IO, String] { cb => IO(cb(Left(new RuntimeException))).as(None) }
    }
  }

  test("ConfigValue.async.failed") {
    check(
      ConfigValue.async[IO, String] { cb => IO(cb(Right(failed))).as(None) },
      failed
    )
  }

  test("ConfigValue.async.loaded") {
    check(
      ConfigValue.async[IO, String] { cb => IO(cb(Right(loaded))).as(None) },
      loaded
    )
  }

  test("ConfigValue.async.missing") {
    check(
      ConfigValue.async[IO, String] { cb => IO(cb(Right(missing))).as(None) },
      missing
    )
  }

  test("ConfigValue.async_.default") {
    check(
      ConfigValue.async_[IO, String] { cb => cb(Right(default)) },
      default
    )
  }

  test("ConfigValue.async_.error") {
    checkLoadFail {
      ConfigValue.async_[IO, String] { cb => cb(Left(new RuntimeException)) }
    }
  }

  test("ConfigValue.async_.failed") {
    check(
      ConfigValue.async_[IO, String] { cb => cb(Right(failed)) },
      failed
    )
  }

  test("ConfigValue.async_.loaded") {
    check(
      ConfigValue.async_[IO, String] { cb => cb(Right(loaded)) },
      loaded
    )
  }

  test("ConfigValue.async_.missing") {
    check(
      ConfigValue.async_[IO, String] { cb => cb(Right(missing)) },
      missing
    )
  }

  test("ConfigValue.attempt.default") {
    checkAttempt(default, Right(defaultValue))
  }

  test("ConfigValue.attempt.failed") {
    checkAttempt(failed, Left(failedError))
  }

  test("ConfigValue.attempt.loaded") {
    checkAttempt(loaded, Right(loadedValue))
  }

  test("ConfigValue.attempt.missing") {
    checkAttempt(missing, Left(missingError))
  }

  sequential.foreach { case (name, first, second, expected) =>
    test(s"ConfigValue.cases.$name") {
      check(first.cases(List(defaultValue, loadedValue))(_ => second), expected)
    }
  }

  test("ConfigValue.cases.case") {
    val value =
      loaded.cases[IO, String](List(defaultValue, loadedValue)) {
        case `loadedValue` => loaded2
        case _             => unexpected
      }

    check(value, loadedWith(ConfigError.Loaded, None, loadedValue2))
  }

  test("ConfigValue.cases.unspecified") {
    check(loaded.cases(Nil)(_ => loaded2), loadedWith(ConfigError.Loaded, None, loadedValue2))
  }

  test("ConfigValue.configValueFlatMap") {
    check(
      ConfigValue.configValueFlatMap[IO].flatMap(loaded)(_ => default),
      loadedWith(loadedError, Some(loadedKey), defaultValue)
    )
  }

  test("ConfigValue.configValueMonad.pure") {
    check(defaultValue.pure[ConfigValue[IO, *]], default)
  }

  test("ConfigValue.configValueMonad.sequence") {
    check(
      List(loaded, default, loaded2).sequence,
      loadedWith(loadedError, None, List(loadedValue, defaultValue, loadedValue2))
    )
  }

  test("ConfigValue.configValueNonEmptyParallel") {
    check(
      Parallel.parProduct(loaded, default)(ConfigValue.configValueNonEmptyParallel),
      loadedWith(loadedError, Some(loadedKey), (loadedValue, defaultValue))
    )
  }

  test("ConfigValue.configValueParApplicative.pure") {
    check(defaultValue.pure[ConfigValue.Par[IO, *]].unwrap, default)
  }

  test("ConfigValue.configValueParApply") {
    val par = ConfigValue.configValueParApply[Effect]
    check(
      par.product(ConfigValue.Par(loaded), ConfigValue.Par(default)).unwrap,
      loadedWith(loadedError, Some(loadedKey), (loadedValue, defaultValue))
    )
  }

  test("ConfigValue.configValueParallel.parSequence") {
    check(
      List(loaded, default).parSequence,
      loadedWith(loadedError, Some(loadedKey), List(loadedValue, defaultValue))
    )
  }

  test("ConfigValue.configValueParallel.parSequence.errors") {
    check(
      List(missing, loaded, missing2).parSequence,
      failedWith[IO, List[String]](missingError.and(loadedError).and(missingError2))
    )
  }

  test("ConfigValue.default.default") {
    check(
      default.default(defaultValue2),
      defaultWith(defaultError, defaultValue2)
    )
  }

  test("ConfigValue.default.failed") {
    check(failed.default(defaultValue), failed)
  }

  test("ConfigValue.default.loaded") {
    check(loaded.default(defaultValue), loaded)
  }

  test("ConfigValue.default.missing") {
    check(
      missing.default(defaultValue),
      defaultWith(missingError, defaultValue)
    )
  }

  test("ConfigValue.default.eqv or(default)") {
    forall { (value: ConfigValue[IO, String], a: String) =>
      val default = value.default(a).to[IO].attempt
      val or = value.or(ciris.default(a)).to[IO].attempt

      (default, or).tupled.use {
        case (Left(_), Left(_))   => IO.pure(success)
        case (Right(a), Right(b)) => IO.pure(expect.eql(b, a))
        case (a, b)               => IO.pure(failure(s"expected $b, found $a"))
      }
    }
  }

  test("ConfigValue.describe") {
    forall { (value: ConfigValue[IO, String], description: String) =>
      val described = value.describe(description).to[IO].attempt
      val original = value.to[IO].attempt

      (described, original).tupled.use {
        case (Left(_), Left(_))   => IO.pure(success)
        case (Right(a), Right(b)) => IO.pure(expect.eql(b, a))
        case (a, b)               => IO.pure(failure(s"expected $b, found $a"))
      }
    }
  }

  test("ConfigValue.eval.default") {
    check(
      ConfigValue.eval(IO(default)),
      default
    )
  }

  test("ConfigValue.eval.error") {
    checkLoadFail {
      ConfigValue.eval(IO.raiseError[ConfigValue[IO, String]](ConfigError("").throwable))
    }
  }

  test("ConfigValue.eval.failed") {
    check(
      ConfigValue.eval(IO(failed)),
      failed
    )
  }

  test("ConfigValue.eval.loaded") {
    check(
      ConfigValue.eval(IO(loaded)),
      loaded
    )
  }

  test("ConfigValue.eval.missing") {
    check(
      ConfigValue.eval(IO(missing)),
      missing
    )
  }

  test("ConfigValue.evalMap.default") {
    check(
      default.evalMap(s => IO(s ++ s)),
      defaultWith(defaultError, defaultValue ++ defaultValue)
    )
  }

  test("ConfigValue.evalMap.default error") {
    checkLoadFail {
      default.evalMap(_ => IO.raiseError[String](ConfigError("").throwable))
    }
  }

  test("ConfigValue.evalMap.failed") {
    check(
      failed.evalMap(s => IO(s ++ s)),
      failed
    )
  }

  test("ConfigValue.evalMap.failed error") {
    checkLoadFail {
      failed.evalMap(_ => IO.raiseError[String](ConfigError("").throwable))
    }
  }

  test("ConfigValue.evalMap.loaded") {
    check(
      loaded.evalMap(s => IO(s ++ s)),
      loadedWith(loadedError, Some(loadedKey), loadedValue ++ loadedValue)
    )
  }

  test("ConfigValue.evalMap.loaded error") {
    checkLoadFail {
      loaded.evalMap(_ => IO.raiseError[String](ConfigError("").throwable))
    }
  }

  test("ConfigValue.evalMap.missing") {
    check(
      missing.evalMap(s => IO(s ++ s)),
      missing
    )
  }

  test("ConfigValue.evalMap.missing error") {
    checkLoadFail {
      missing.evalMap(_ => IO.raiseError[String](ConfigError("").throwable))
    }
  }

  test("ConfigValue.evalTap.loaded") {
    Ref[IO].empty[Option[String]].flatMap { capture =>
      (
        checkLoad(
          loaded.evalTap(s => capture.set(s.some)),
          loadedValue
        ),
        capture.get.map(expect.eql(loadedValue.some, _))
      ).mapN(_ and _)
    }
  }

  test("ConfigValue.evalTap.default") {
    Ref[IO].empty[Option[String]].flatMap { capture =>
      (
        checkLoad(
          default.evalTap(s => capture.set(s.some)),
          defaultValue
        ),
        capture.get.map(expect.eql(defaultValue.some, _))
      ).mapN(_ and _)
    }
  }

  test("ConfigValue.evalTap.missing") {
    Ref[IO].empty[Option[String]].flatMap { capture =>
      (
        checkError(
          missing.evalTap(s => capture.set(s.some)),
          missingError
        ),
        capture.get.map(expect.eql(none[String], _))
      ).mapN(_ and _)
    }
  }

  test("ConfigValue.evalTap.failed") {
    Ref[IO].empty[Option[String]].flatMap { capture =>
      (
        checkError(
          failed.evalTap(s => capture.set(s.some)),
          failedError
        ),
        capture.get.map(expect.eql(none[String], _))
      ).mapN(_ and _)
    }
  }

  test("ConfigValue.evalAttemptTap.loaded") {
    Ref[IO].empty[Option[Either[ConfigError, String]]].flatMap { capture =>
      (
        checkLoad(
          loaded.evalAttemptTap(s => capture.set(s.some)),
          loadedValue
        ),
        capture.get.map(expect.eql(loadedValue.asRight[ConfigError].some, _))
      ).mapN(_ and _)
    }
  }

  test("ConfigValue.evalAttemptTap.default") {
    Ref[IO].empty[Option[Either[ConfigError, String]]].flatMap { capture =>
      (
        checkLoad(
          default.evalAttemptTap(s => capture.set(s.some)),
          defaultValue
        ),
        capture.get.map(expect.eql(defaultValue.asRight[ConfigError].some, _))
      ).mapN(_ and _)
    }
  }

  test("ConfigValue.evalAttemptTap.missing") {
    Ref[IO].empty[Option[Either[ConfigError, String]]].flatMap { capture =>
      (
        checkError(
          missing.evalAttemptTap(s => capture.set(s.some)),
          missingError
        ),
        capture.get.map(expect.eql(missingError.asLeft[String].some, _))
      ).mapN(_ and _)
    }
  }

  test("ConfigValue.evalAttemptTap.failed") {
    Ref[IO].empty[Option[Either[ConfigError, String]]].flatMap { capture =>
      (
        checkError(
          failed.evalAttemptTap(s => capture.set(s.some)),
          failedError
        ),
        capture.get.map(expect.eql(failedError.asLeft[String].some, _))
      ).mapN(_ and _)
    }
  }

  test("ConfigValue.flatMap.default >> default") {
    check(
      default >> default2,
      defaultWith(defaultError2, defaultValue2)
    )
  }

  test("ConfigValue.flatMap.default >> failed") {
    check(default >> failed, failed)
  }

  test("ConfigValue.flatMap.default >> loaded") {
    check(default >> loaded, loaded)
  }

  test("ConfigValue.flatMap.default >> missing") {
    check(default >> missing, missing)
  }

  test("ConfigValue.flatMap.default2 >> loaded") {
    check(
      default2 >> loaded,
      loadedWith(loadedError, None, loadedValue)
    )
  }

  test("ConfigValue.flatMap.failed >> default") {
    check(failed >> default, failed)
  }

  test("ConfigValue.flatMap.failed >> failed") {
    check(failed >> failed2, failed)
  }

  test("ConfigValue.flatMap.failed >> loaded") {
    check(failed >> loaded, failed)
  }

  test("ConfigValue.flatMap.failed >> missing") {
    check(failed >> missing, failed)
  }

  test("ConfigValue.flatMap.loaded >> default") {
    check(
      loaded >> default,
      loadedWith(loadedError, Some(loadedKey), defaultValue)
    )
  }

  test("ConfigValue.flatMap.loaded >> default2") {
    check(
      loaded >> default2,
      loadedWith(loadedError, None, defaultValue2)
    )
  }

  test("ConfigValue.flatMap.loaded >> failed") {
    check(
      loaded >> failed,
      failedWith[IO, String](ConfigError.Loaded.and(failedError))
    )
  }

  test("ConfigValue.flatMap.loaded >> loaded") {
    check(
      loaded >> loaded2,
      loadedWith(ConfigError.Loaded, None, loadedValue2)
    )
  }

  test("ConfigValue.flatMap.loaded >> missing") {
    check(
      loaded >> missing,
      failedWith[IO, String](ConfigError.Loaded.and(missingError))
    )
  }

  test("ConfigValue.flatMap.missing >> default") {
    check(missing >> default, missing)
  }

  test("ConfigValue.flatMap.missing >> failed") {
    check(missing >> failed, missing)
  }

  test("ConfigValue.flatMap.missing >> loaded") {
    check(missing >> loaded, missing)
  }

  test("ConfigValue.flatMap.missing >> missing") {
    check(missing >> missing2, missing)
  }

  sequential.foreach { case (name, first, second, expected) =>
    test(s"ConfigValue.ifS.$name") {
      (
        check(first.map(_ => true).ifS(second, unexpected), expected),
        check(first.map(_ => false).ifS(unexpected, second), expected)
      ).mapN(_ and _)
    }
  }

  sequential.foreach { case (name, first, second, expected) =>
    test(s"ConfigValue.whenS.$name") {
      (
        check(first.map(_ => true).whenS(second), expected.map(_.some)),
        check(first.map(_ => false).whenS(unexpected[String]), first.map(_ => none[String]))
      ).mapN(_ and _)
    }
  }

  test("ConfigValue.load.default") {
    checkLoad(default, defaultValue)
  }

  test("ConfigValue.load.failed") {
    checkLoadFail(failed)
  }

  test("ConfigValue.load.loaded") {
    checkLoad(loaded, loadedValue)
  }

  test("ConfigValue.load.missing") {
    checkLoadFail(missing)
  }

  test("ConfigValue.option.default") {
    check(default.option, defaultWith(defaultError, none[String]))
  }

  test("ConfigValue.option.failed") {
    check(failed.option, failed.asInstanceOf[ConfigValue[IO, Option[String]]])
  }

  test("ConfigValue.option.loaded") {
    check(loaded.option, loadedWith(loadedError, Some(loadedKey), loadedValue.some))
  }

  test("ConfigValue.option.missing") {
    check(missing.option, defaultWith(missingError, none[String]))
  }

  test("ConfigValue.option.eqv map(_.some).default(None)") {
    forall { (value: ConfigValue[IO, String]) =>
      val option = value.option.to[IO].attempt
      val default = value.map(_.some).default(None).to[IO].attempt

      (option, default).tupled.use {
        case (Left(_), Left(_))   => IO.pure(success)
        case (Right(a), Right(b)) => IO.pure(expect.eql(b, a))
        case (a, b)               => IO.pure(failure(s"expected $b, found $a"))
      }
    }
  }

  test("ConfigValue.or.failed or failed") {
    check(failed.or(failed2), failed)
  }

  test("ConfigValue.or.failed or loaded") {
    check(failed.or(loaded), failed)
  }

  test("ConfigValue.or.failed or missing") {
    check(failed.or(missing), failed)
  }

  test("ConfigValue.or.failed or default") {
    check(failed.or(default), failed)
  }

  test("ConfigValue.or.loaded or failed") {
    check(loaded.or(failed), loaded)
  }

  test("ConfigValue.or.loaded or loaded") {
    check(loaded.or(loaded2), loaded)
  }

  test("ConfigValue.or.loaded or missing") {
    check(loaded.or(missing), loaded)
  }

  test("ConfigValue.or.loaded or default") {
    check(loaded.or(default), loaded)
  }

  test("ConfigValue.or.missing or failed") {
    check(
      missing.or(failed),
      failedWith[IO, String](missingError.or(failedError))
    )
  }

  test("ConfigValue.or.missing or loaded") {
    check(
      missing.or(loaded),
      loadedWith(missingError.or(ConfigError.Loaded), Some(loadedKey), loadedValue)
    )
  }

  test("ConfigValue.or.missing or missing") {
    check(
      missing.or(missing2),
      failedWith[IO, String](missingError.or(missingError2))
    )
  }

  test("ConfigValue.or.missing or default") {
    check(
      missing.or(default),
      defaultWith(missingError.or(defaultError), defaultValue)
    )
  }

  test("ConfigValue.or.default or failed") {
    check(
      default.or(failed),
      failedWith[IO, String](defaultError.or(failedError))
    )
  }

  test("ConfigValue.or.default or loaded") {
    check(
      default.or(loaded),
      loadedWith(defaultError.or(ConfigError.Loaded), Some(loadedKey), loadedValue)
    )
  }

  test("ConfigValue.or.default or missing") {
    check(
      default.or(missing),
      defaultWith(defaultError.or(missingError), defaultValue)
    )
  }

  test("ConfigValue.or.default or default") {
    check(
      default.or(default2),
      defaultWith(defaultError.or(defaultError2), defaultValue2)
    )
  }

  test("ConfigValue.parallel.(default, default).parTupled") {
    check(
      (default, default2).parTupled,
      defaultWith(defaultError2, (defaultValue, defaultValue2))
    )
  }

  test("ConfigValue.parallel.(default, failed).parTupled") {
    check(
      (default, failed).parTupled,
      failed.asInstanceOf[ConfigValue[IO, (String, String)]]
    )
  }

  test("ConfigValue.parallel.(default, loaded).parTupled") {
    check(
      (default, loaded).parTupled,
      loadedWith(loadedError, Some(loadedKey), (defaultValue, loadedValue))
    )
  }

  test("ConfigValue.parallel.(default2, loaded).parTupled") {
    check(
      (default2, loaded).parTupled,
      loadedWith(loadedError, None, (defaultValue2, loadedValue))
    )
  }

  test("ConfigValue.parallel.(default, missing).parTupled") {
    check(
      (default, missing).parTupled,
      failedWith[IO, (String, String)](missingError)
    )
  }

  test("ConfigValue.parallel.(failed, default).parTupled") {
    check(
      (failed, default).parTupled,
      failed.asInstanceOf[ConfigValue[IO, (String, String)]]
    )
  }

  test("ConfigValue.parallel.(failed, failed).parTupled") {
    check(
      (failed, failed2).parTupled,
      failedWith[IO, (String, String)](failedError.and(failedError2))
    )
  }

  test("ConfigValue.parallel.(failed, loaded).parTupled") {
    check(
      (failed, loaded).parTupled,
      failedWith[IO, (String, String)](failedError.and(loadedError))
    )
  }

  test("ConfigValue.parallel.(failed, missing).parTupled") {
    check(
      (failed, missing).parTupled,
      failedWith[IO, (String, String)](failedError.and(missingError))
    )
  }

  test("ConfigValue.parallel.(loaded, default).parTupled") {
    check(
      (loaded, default).parTupled,
      loadedWith(loadedError, Some(loadedKey), (loadedValue, defaultValue))
    )
  }

  test("ConfigValue.parallel.(loaded, default2).parTupled") {
    check(
      (loaded, default2).parTupled,
      loadedWith(loadedError, None, (loadedValue, defaultValue2))
    )
  }

  test("ConfigValue.parallel.(loaded, failed).parTupled") {
    check(
      (loaded, failed).parTupled,
      failedWith[IO, (String, String)](loadedError.and(failedError))
    )
  }

  test("ConfigValue.parallel.(loaded, loaded).parTupled") {
    check(
      (loaded, loaded2).parTupled,
      loadedWith(ConfigError.Loaded, None, (loadedValue, loadedValue2))
    )
  }

  test("ConfigValue.parallel.(loaded, missing).parTupled") {
    check(
      (loaded, missing).parTupled,
      failedWith[IO, (String, String)](loadedError.and(missingError))
    )
  }

  test("ConfigValue.parallel.(missing, default).parTupled") {
    check(
      (missing, default).parTupled,
      failedWith[IO, (String, String)](missingError)
    )
  }

  test("ConfigValue.parallel.(missing, failed).parTupled") {
    check(
      (missing, failed).parTupled,
      failedWith[IO, (String, String)](missingError.and(failedError))
    )
  }

  test("ConfigValue.parallel.(missing, loaded).parTupled") {
    check(
      (missing, loaded).parTupled,
      failedWith[IO, (String, String)](missingError.and(loadedError))
    )
  }

  test("ConfigValue.parallel.(missing, missing).parTupled") {
    check(
      (missing, missing2).parTupled,
      failedWith[IO, (String, String)](missingError.and(missingError2))
    )
  }

  test("ConfigValue.pure") {
    check(ConfigValue.pure(defaultValue), default)
  }

  test("ConfigValue.redacted.default") {
    val defaultSensitive =
      ConfigValue.pure(
        ConfigEntry.Default(
          ConfigError.sensitive("message", "redactedMessage"),
          () => defaultValue
        )
      )

    checkError(defaultSensitive.redacted, ConfigError("redactedMessage"))
  }

  test("ConfigValue.redacted.failed") {
    val failedSensitive =
      ConfigValue.failed[String](
        ConfigError.sensitive("message", "redactedMessage")
      )

    checkError(failedSensitive.redacted, ConfigError("redactedMessage"))
  }

  test("ConfigValue.redacted.loaded") {
    val loadedSensitive =
      ConfigValue.pure(
        ConfigEntry.Loaded(
          ConfigError.sensitive("message", "redactedMessage"),
          Some(loadedKey),
          loadedValue
        )
      )

    checkError(loadedSensitive.redacted, ConfigError("redactedMessage"))
  }

  test("ConfigValue.resource") {
    var acquired = false
    var released = false

    val acquire =
      IO {
        acquired = true
        ConfigValue.default("value")
      }

    val release =
      (_: ConfigValue[IO, String]) =>
        IO {
          released = true
          ()
        }

    val input =
      Resource.make(acquire)(release)

    val output =
      ConfigValue.resource(input).resource[IO]

    val unused = expect(!acquired && !released)

    output
      .use(_ => IO(expect(acquired)))
      .map(used => unused and used and expect(released))
  }

  test("ConfigValue.secret.default") {
    check(default.secret, defaultWith(defaultError, Secret(defaultValue)))
  }

  test("ConfigValue.secret.default sensitive") {
    val defaultSensitive =
      ConfigValue.pure(
        ConfigEntry.Default(
          ConfigError.sensitive("message", "redactedMessage"),
          defaultValue
        )
      )

    checkError(defaultSensitive.secret, ConfigError("redactedMessage"))
  }

  test("ConfigValue.secret.failed") {
    check(failed.secret, failed.asInstanceOf[ConfigValue[IO, Secret[String]]])
  }

  test("ConfigValue.secret.failed sensitive") {
    val failedSensitive =
      ConfigValue.failed[String](
        ConfigError.sensitive("message", "redactedMessage")
      )

    checkError(failedSensitive.secret, ConfigError("redactedMessage"))
  }

  test("ConfigValue.secret.loaded") {
    check(loaded.secret, loadedWith(loadedError, Some(loadedKey), Secret(loadedValue)))
  }

  test("ConfigValue.secret.loaded sensitive") {
    val loadedSensitive =
      ConfigValue.pure(
        ConfigEntry.Loaded(
          ConfigError.sensitive("message", "redactedMessage"),
          Some(loadedKey),
          loadedValue
        )
      )

    checkError(loadedSensitive.secret, ConfigError("redactedMessage"))
  }

  test("ConfigValue.secret.missing") {
    check(missing.secret, missing.asInstanceOf[ConfigValue[IO, Secret[String]]])
  }

  sequential.foreach { case (name, first, second, expected) =>
    test(s"ConfigValue.select.$name") {
      check(first.map(_.asLeft[String]).select(second.map(b => (_: String) => b)), expected)
    }
  }

  test("ConfigValue.select.default right") {
    check(default.map(_.asRight[String]).select(unexpected[String => String]), default)
  }

  test("ConfigValue.select.failed right") {
    check(failed.map(_.asRight[String]).select(unexpected[String => String]), failed)
  }

  test("ConfigValue.select.loaded right") {
    check(loaded.map(_.asRight[String]).select(unexpected[String => String]), loaded)
  }

  test("ConfigValue.select.missing right") {
    check(missing.map(_.asRight[String]).select(unexpected[String => String]), missing)
  }

  def base64(s: String): String =
    new String(Base64.getEncoder.encode(s.getBytes("UTF-8")), "UTF-8")

  def decodeBase64(s: String): Try[String] =
    Try(new String(Base64.getDecoder.decode(s.replaceAll("\\s+", "").getBytes("UTF-8")), "UTF-8"))

  test("ConfigValue.base64") {
    forall { (s: String) =>
      check(
        ConfigValue.default(base64(s)).base64,
        ConfigValue.default(s)
      )
    }
  }

  test("ConfigValue.secret.base64") {
    forall { (s: String) =>
      check(
        ConfigValue.default(base64(s)).secret.base64,
        ConfigValue.default(s).secret
      )
    }
  }

  test("ConfigValue.base64.error") {
    val gen = arbitrary[String].retryUntil(decodeBase64(_).isFailure)
    forall(gen) { s =>
      checkError(
        ConfigValue.default(s).base64,
        ConfigError("Unable to base64 decode")
      )
    }
  }

  // 0xff never occurs in valid UTF-8
  val invalidUtf8Base64Gen: Gen[String] =
    arbitrary[List[Byte]].map { bytes =>
      Base64.getEncoder.encodeToString((0xff.toByte :: bytes).toArray)
    }

  test("ConfigValue.base64.error invalid utf-8") {
    forall(invalidUtf8Base64Gen) { s =>
      check(
        ConfigValue.default(s).base64,
        failedWith[IO, String](
          ConfigError("Unable to base64 decode: decoded value is not valid UTF-8")
        )
      )
    }
  }

  test("ConfigValue.base64.error invalid utf-8 with key") {
    forall(invalidUtf8Base64Gen) { s =>
      check(
        ConfigValue.loaded(loadedKey, s).base64,
        failedWith[IO, String](
          ConfigError.Loaded.or(
            ConfigError("Unable to base64 decode loadedKey: decoded value is not valid UTF-8")
          )
        )
      )
    }
  }
}
