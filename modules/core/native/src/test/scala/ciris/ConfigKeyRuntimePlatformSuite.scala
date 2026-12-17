/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris

import java.nio.charset.Charset
import java.nio.file.Path
import weaver.SimpleIOSuite
import weaver.scalacheck.Checkers

object ConfigKeyRuntimePlatformSuite extends SimpleIOSuite with Checkers with Generators {
  test("ConfigKey.file") {
    forall { (path: Path, charset: Charset) =>
      val description = ConfigKey.file(path, charset).description
      expect.eql(s"file at $path with charset $charset", description)
    }
  }
}
