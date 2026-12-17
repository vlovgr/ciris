/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import cats.Show
import ciris.refined.internal.TypeName
import eu.timepit.refined.api.{RefType, Validate}

package object refined {
  implicit final def refTypeConfigDecoder[F[_, _], A, B, P](
    implicit decoder: ConfigDecoder[A, B],
    refType: RefType[F],
    show: Show[B],
    validate: Validate[B, P],
    typeName: TypeName[F[B, P]]
  ): ConfigDecoder[A, F[B, P]] = {
    val refine = refType.refine[P]
    val refined =
      ConfigDecoder.withTypeName(Some(typeName.value))(decoder.mapEither { (key, b) =>
        refine(b).left.map(reason => ConfigError.decode(typeName.value, key, b, Some(reason)))
      })

    decoder match {
      case codec: ConfigCodec[A, B] =>
        refined.withEncoder(value => codec.encode(refType.unwrap(value)))
      case _ =>
        refined
    }
  }
}
