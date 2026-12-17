/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import com.comcast.ip4s._
import org.http4s.Header
import org.http4s.Uri
import org.http4s.headers.Origin

package object http4s {
  implicit final val hostConfigDecoder: ConfigDecoder[String, Host] =
    ConfigCodec[String].imapOption("Host")(Host.fromString)(_.toString)

  implicit final val hostnameConfigDecoder: ConfigDecoder[String, Hostname] =
    ConfigCodec[String].imapOption("Hostname")(Hostname.fromString)(_.toString)

  implicit final val ipAddressConfigDecoder: ConfigDecoder[String, IpAddress] =
    ConfigCodec[String].imapOption("IpAddress")(IpAddress.fromString)(_.toString)

  implicit final val portConfigDecoder: ConfigDecoder[String, Port] =
    ConfigCodec[String].imapOption("Port")(Port.fromString)(_.toString)

  implicit final val uriConfigDecoder: ConfigDecoder[String, Uri] =
    ConfigCodec[String].imapOption("Uri")(Uri.fromString(_).toOption)(_.renderString)

  implicit final val originConfigDecoder: ConfigDecoder[String, Origin] =
    ConfigCodec[String].imapOption("Origin")(Origin.parse(_).toOption)(Header[Origin].value)
}
