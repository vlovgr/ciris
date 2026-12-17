/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import _root_.squants.{Dimension, Quantity}

package object squants {
  implicit final def stringQuantityConfigDecoder[A <: Quantity[A]](
    implicit dimension: Dimension[A]
  ): ConfigDecoder[String, A] =
    ConfigCodec[String].imapOption(dimension.name) { s => dimension.parseString(s).toOption } {
      quantity => s"${quantity.value} ${quantity.unit.symbol}"
    }
}
