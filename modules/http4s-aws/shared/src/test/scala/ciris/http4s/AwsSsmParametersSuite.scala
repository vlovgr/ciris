/*
 * Copyright 2017 Viktor Rudebeck
 *
 * SPDX-License-Identifier: MIT
 */

package ciris.http4s

import cats.data.Chain
import cats.data.NonEmptyList
import cats.effect.IO
import cats.effect.Ref
import cats.syntax.all._
import ciris.ConfigKey
import ciris.ConfigNode
import ciris.http4s.aws.AwsSsmParameters
import ciris.http4s.aws.AwsSsmParameters.UnexpectedError
import com.magine.aws.Region
import io.circe.Json
import io.circe.parser.parse
import org.http4s.HttpApp
import org.http4s.MediaType
import org.http4s.Method
import org.http4s.Request
import org.http4s.Response
import org.http4s.Status
import org.http4s.client.Client
import org.http4s.client.middleware.RetryPolicy
import org.http4s.headers.`Content-Type`
import org.http4s.syntax.literals._
import org.typelevel.ci._
import scala.concurrent.duration.Duration
import weaver.SimpleIOSuite

object AwsSsmParametersSuite extends SimpleIOSuite {
  type Recorded = (Request[IO], String)

  def recordingClient(
    response: Response[IO],
    responses: Response[IO]*
  ): IO[(Client[IO], IO[List[Recorded]])] =
    (
      Ref[IO].of(NonEmptyList(response, responses.toList)),
      Ref[IO].of(List.empty[Recorded])
    ).mapN { (remaining, recorded) =>
      val next =
        remaining.modify {
          case NonEmptyList(last, Nil)          => (NonEmptyList.one(last), last)
          case NonEmptyList(head, next :: rest) => (NonEmptyList(next, rest), head)
        }

      val app =
        HttpApp[IO] { request =>
          request.as[String].flatMap { body =>
            recorded.update(_ :+ ((request, body))) >> next
          }
        }

      (Client.fromHttpApp(app), recorded.get)
    }

  def recording(response: Response[IO]): IO[(AwsSsmParameters[IO], IO[List[Recorded]])] =
    recordingClient(response).map { case (client, recorded) =>
      (AwsSsmParameters.fromSigningClient(client, Region.EU_WEST_1), recorded)
    }

  def jsonResponse(status: Status, body: Json): Response[IO] =
    Response[IO](status)
      .withEntity(body.noSpaces)
      .withContentType(`Content-Type`(new MediaType("application", "x-amz-json-1.1")))

  def parameterResponse(value: String): Response[IO] =
    jsonResponse(
      Status.Ok,
      Json.obj(
        "Parameter" -> Json.obj(
          "Name" -> Json.fromString("name"),
          "Type" -> Json.fromString("SecureString"),
          "Value" -> Json.fromString(value),
          "Version" -> Json.fromInt(1)
        )
      )
    )

  def errorResponse(status: Status, errorType: String, message: Option[String]): Response[IO] =
    jsonResponse(
      status,
      Json.fromFields(
        ("__type" -> Json.fromString(errorType)) ::
          message.map(message => "message" -> Json.fromString(message)).toList
      )
    )

  test("fromSigningClient.loaded") {
    recording(parameterResponse("value")).flatMap { case (parameters, _) =>
      parameters("name").load[IO].map(_.value).map(expect.eql("value", _))
    }
  }

  test("fromSigningClient.node") {
    recording(parameterResponse("value")).map { case (parameters, _) =>
      val key = ConfigKey("parameter name from AWS SSM")
      expect.same(ConfigNode.Secret(ConfigNode.Key(key, Some("String"))), parameters("name").node)
    }
  }

  test("fromSigningClient.fields") {
    recording(parameterResponse("value")).map { case (parameters, _) =>
      val fields = parameters("name").fields.toList
      expect.eql(List(List(ConfigKey("parameter name from AWS SSM"))), fields.map(_.keys)) and
        expect.eql(List(true), fields.map(_.secret)) and
        expect.eql(List(Some("String")), fields.map(_.typeName)) and
        expect.eql(
          """|| Key                           | Type     | Required | Secret |
             || ----------------------------- | -------- | -------- | ------ |
             || Parameter `name` from AWS SSM | `String` | Yes      | Yes    |""".stripMargin,
          parameters("name").fields.renderMarkdown
        )
    }
  }

  test("fromSigningClient.request") {
    recording(parameterResponse("value")).flatMap { case (parameters, recorded) =>
      parameters("name").load[IO] >> recorded.map { requests =>
        matches(requests) { case List((request, body)) =>
          expect.same(Method.POST, request.method) and
            expect.same(uri"https://ssm.eu-west-1.amazonaws.com", request.uri) and
            expect.eql(
              Some("AmazonSSM.GetParameter"),
              request.headers.get(ci"X-Amz-Target").map(_.head.value)
            ) and
            expect.eql(
              Some("application/x-amz-json-1.1"),
              request.headers.get(ci"Content-Type").map(_.head.value)
            ) and
            expect.same(
              Right(Json.obj("Name" -> Json.fromString("name"), "WithDecryption" -> Json.True)),
              parse(body)
            )
        }
      }
    }
  }

  List(
    "ParameterNotFound",
    "ParameterVersionNotFound",
    "com.amazonaws.ssm#ParameterNotFound",
    "ParameterNotFound:http://internal.amazon.com/coral/com.amazonaws.ssm/"
  ).foreach { errorType =>
    test(s"fromSigningClient.missing $errorType") {
      recording(errorResponse(Status.BadRequest, errorType, None)).flatMap { case (parameters, _) =>
        val parameter = parameters("name")

        val attempt =
          parameter
            .attempt[IO]
            .map(_.leftMap(_.messages))
            .map(expect.same(Left(Chain.one("Missing parameter name from AWS SSM")), _))

        val option =
          parameter.option.load[IO].map(expect.same(None, _))

        (attempt, option).mapN(_ and _)
      }
    }
  }

  test("fromSigningClient.unexpected") {
    recording(errorResponse(Status.BadRequest, "InvalidKeyId", Some("Invalid key"))).flatMap {
      case (parameters, _) =>
        parameters("name").load[IO].attemptNarrow[UnexpectedError].map { result =>
          matches(result) { case Left(error) =>
            expect.same(
              UnexpectedError("InvalidKeyId", Some("Invalid key"), Status.BadRequest),
              error
            ) and
              expect.eql(
                "unexpected HTTP status 400 Bad Request with error code InvalidKeyId for parameter name: Invalid key",
                error.getMessage
              )
          }
        }
    }
  }

  test("fromSigningClient.unexpected namespaced") {
    recording(errorResponse(Status.BadRequest, "com.amazonaws.ssm#InvalidKeyId", None)).flatMap {
      case (parameters, _) =>
        parameters("name").load[IO].attemptNarrow[UnexpectedError].map { result =>
          matches(result) { case Left(error) => expect.eql("InvalidKeyId", error.errorCode) }
        }
    }
  }

  val throttledResponse: Response[IO] =
    errorResponse(Status.BadRequest, "ThrottlingException", Some("Rate exceeded"))

  test("fromSigningClient.throttled") {
    recordingClient(throttledResponse, parameterResponse("value")).flatMap {
      case (client, recorded) =>
        val parameters = AwsSsmParameters.fromSigningClient(client, Region.EU_WEST_1)
        val loaded = parameters("name").load[IO].map(_.value).map(expect.eql("value", _))
        (loaded, recorded.map(_.size).map(expect.eql(2, _))).mapN(_ and _)
    }
  }

  test("fromSigningClient.throttled retries exhausted") {
    val retryPolicy =
      RetryPolicy[IO](
        RetryPolicy.exponentialBackoff(maxWait = Duration.Zero, maxRetry = 2),
        (_, result) => RetryPolicy.isErrorOrRetriableStatus(result)
      )

    recordingClient(throttledResponse).flatMap { case (client, recorded) =>
      val parameters = AwsSsmParameters.fromSigningClient(client, Region.EU_WEST_1, retryPolicy)
      val expected =
        "unexpected HTTP status 400 Bad Request with error code ThrottlingException for parameter name: Rate exceeded"
      val message =
        parameters("name").load[IO].attemptNarrow[UnexpectedError].map { result =>
          matches(result) { case Left(error) => expect.eql(expected, error.getMessage) }
        }
      (message, recorded.map(_.size).map(expect.eql(3, _))).mapN(_ and _)
    }
  }
}
