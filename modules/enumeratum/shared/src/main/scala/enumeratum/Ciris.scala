/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package enumeratum

import ciris.ConfigCodec
import ciris.ConfigDecoder
import enumeratum.internal.TypeName

object Ciris {
  final def enumConfigCodec[A <: EnumEntry](
    `enum`: Enum[A]
  )(implicit typeName: TypeName[A]): ConfigCodec[String, A] =
    ConfigCodec[String].imapOption(typeName.value)(`enum`.withNameOption)(_.entryName)

  final def enumConfigDecoder[A <: EnumEntry](
    `enum`: Enum[A]
  )(implicit typeName: TypeName[A]): ConfigDecoder[String, A] =
    enumConfigCodec(`enum`)
}
