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
import org.http4s.syntax.literals._
import org.http4s.Uri
import org.http4s.headers.Origin
import weaver.Expectations
import weaver.SimpleIOSuite

object Http4sSuite extends SimpleIOSuite {
  def checkCodec[A](a: A)(implicit decoder: ConfigDecoder[String, A]): Expectations = {
    val codec = decoder.asInstanceOf[ConfigCodec[String, A]]
    expect.same(Right(a), codec.decode(None, codec.encode(a)))
  }

  pureTest("codecs") {
    checkCodec[Host](host"localhost") and
      checkCodec[Host](ip"0.0.0.0") and
      checkCodec[Host](ip"::1") and
      checkCodec[Hostname](host"cir.is") and
      checkCodec[IpAddress](ip"192.168.0.1") and
      checkCodec[IpAddress](ip"2001:db8::1") and
      checkCodec[Port](port"8080") and
      checkCodec[Uri](uri"https://cir.is:8080/path?query=value#fragment") and
      checkCodec[Origin](Origin.parse("https://cir.is:443 http://github.com").toOption.get) and
      checkCodec[Origin](Origin.Null)
  }

  test("hostConfigDecoder.error") {
    default("").as[Host].attempt[IO].map(result => expect(result.isLeft))
  }

  test("hostConfigDecoder.success") {
    val first =
      default("localhost").as[Host].attempt[IO].map(expect.same(Right(host"localhost"), _))

    val second =
      default("0.0.0.0").as[Host].attempt[IO].map(expect.same(Right(ip"0.0.0.0"), _))

    val third =
      default("::1").as[Host].attempt[IO].map(expect.same(Right(ip"::1"), _))

    (first, second, third).mapN(_ and _ and _)
  }

  test("hostnameConfigDecoder.error") {
    default("::1").as[Hostname].attempt[IO].map(result => expect(result.isLeft))
  }

  test("hostnameConfigDecoder.success") {
    default("localhost").as[Hostname].attempt[IO].map(expect.same(Right(host"localhost"), _))
  }

  test("ipAddressConfigDecoder.error") {
    default("localhost").as[IpAddress].attempt[IO].map(result => expect(result.isLeft))
  }

  test("ipAddressConfigDecoder.success") {
    val first =
      default("0.0.0.0").as[IpAddress].attempt[IO].map(expect.same(Right(ip"0.0.0.0"), _))

    val second =
      default("::1").as[IpAddress].attempt[IO].map(expect.same(Right(ip"::1"), _))

    (first, second).mapN(_ and _)
  }

  test("portConfigDecoder.error") {
    default("").as[Port].attempt[IO].map(result => expect(result.isLeft))
  }

  test("portConfigDecoder.success") {
    default("12345").as[Port].attempt[IO].map(expect.same(Right(port"12345"), _))
  }

  test("uriConfigDecoder.error") {
    default("invalid uri").as[Uri].attempt[IO].map(result => expect(result.isLeft))
  }

  test("uriConfigDecoder.success") {
    default("https://github.com/vlovgr/ciris")
      .as[Uri]
      .attempt[IO]
      .map(expect.same(Right(uri"https://github.com/vlovgr/ciris"), _))
  }

  test("originConfigDecoder.error") {
    default("invalid origin").as[Origin].attempt[IO].map(result => expect(result.isLeft))
  }

  test("originConfigDecoder.success") {
    default("https://cir.is:443 http://github.com")
      .as[Origin]
      .attempt[IO]
      .map { result =>
        expect.same(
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
          ),
          result
        )
      }
  }
}
