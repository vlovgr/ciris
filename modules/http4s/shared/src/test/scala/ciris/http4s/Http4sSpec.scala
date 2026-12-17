/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris.http4s

import cats.data.NonEmptyList
import cats.effect.IO
import cats.syntax.all._
import ciris._
import com.comcast.ip4s._
import munit.CatsEffectSuite
import org.http4s.syntax.literals._
import org.http4s.Uri
import org.http4s.headers.Origin

final class Http4sSpec extends CatsEffectSuite {
  def checkCodec[A](a: A)(implicit decoder: ConfigDecoder[String, A]): Unit = {
    val codec = decoder.asInstanceOf[ConfigCodec[String, A]]
    assertEquals(codec.decode(None, codec.encode(a)), Right(a))
  }

  test("codecs") {
    checkCodec[Host](host"localhost")
    checkCodec[Host](ip"0.0.0.0")
    checkCodec[Host](ip"::1")
    checkCodec[Hostname](host"cir.is")
    checkCodec[IpAddress](ip"192.168.0.1")
    checkCodec[IpAddress](ip"2001:db8::1")
    checkCodec[Port](port"8080")
    checkCodec[Uri](uri"https://cir.is:8080/path?query=value#fragment")
    checkCodec[Origin](Origin.parse("https://cir.is:443 http://github.com").toOption.get)
    checkCodec[Origin](Origin.Null)
  }

  test("hostConfigDecoder.error") {
    default("").as[Host].attempt[IO].map(_.isLeft).assert
  }

  test("hostConfigDecoder.success") {
    val first =
      default("localhost").as[Host].attempt[IO].assertEquals(Right(host"localhost"))

    val second =
      default("0.0.0.0").as[Host].attempt[IO].assertEquals(Right(ip"0.0.0.0"))

    val third =
      default("::1").as[Host].attempt[IO].assertEquals(Right(ip"::1"))

    (first, second, third).tupled.void
  }

  test("hostnameConfigDecoder.error") {
    default("::1").as[Hostname].attempt[IO].map(_.isLeft).assert
  }

  test("hostnameConfigDecoder.success") {
    default("localhost").as[Hostname].attempt[IO].assertEquals(Right(host"localhost"))
  }

  test("ipAddressConfigDecoder.error") {
    default("localhost").as[IpAddress].attempt[IO].map(_.isLeft).assert
  }

  test("ipAddressConfigDecoder.success") {
    val first =
      default("0.0.0.0").as[IpAddress].attempt[IO].assertEquals(Right(ip"0.0.0.0"))

    val second =
      default("::1").as[IpAddress].attempt[IO].assertEquals(Right(ip"::1"))

    (first, second).tupled.void
  }

  test("portConfigDecoder.error") {
    default("").as[Port].attempt[IO].map(_.isLeft).assert
  }

  test("portConfigDecoder.success") {
    default("12345").as[Port].attempt[IO].assertEquals(Right(port"12345"))
  }

  test("uriConfigDecoder.error") {
    default("invalid uri").as[Uri].attempt[IO].map(_.isLeft).assert
  }

  test("uriConfigDecoder.success") {
    default("https://github.com/vlovgr/ciris")
      .as[Uri]
      .attempt[IO]
      .assertEquals(Right(uri"https://github.com/vlovgr/ciris"))
  }

  test("originConfigDecoder.error") {
    default("invalid origin").as[Origin].attempt[IO].map(_.isLeft).assert
  }

  test("originConfigDecoder.success") {
    default("https://cir.is:443 http://github.com")
      .as[Origin]
      .attempt[IO]
      .assertEquals(
        Right(
          Origin
            .HostList(
              NonEmptyList
                .of(
                  Origin.Host(Uri.Scheme.https, Uri.Host.fromIp4sHost(host"cir.is"), Some(443)),
                  Origin.Host(
                    Uri.Scheme.http,
                    Uri.Host.fromIp4sHost(host"github.com"),
                    None
                  )
                )
            )
        )
      )
  }
}
