# AI Email Template Generator

A Java 21 and Spring Boot backend that takes an email purpose, recipient name, and tone and returns a subject and body. It uses Gemini through an OpenAI-compatible Chat Completions API.

## Build and test

Install JDK 21 and put `java` on your `PATH`. From the project root, use the included Maven Wrapper. Allow internet access on the first build so it can download Maven and dependencies.

| Task | Windows PowerShell | macOS or Linux |
| --- | --- | --- |
| Run tests | `.\mvnw.cmd test` | `./mvnw test` |
| Run tests and build the executable JAR | `.\mvnw.cmd clean package` | `./mvnw clean package` |

The JAR is written to `target/ai-email-template-generator-0.0.1-SNAPSHOT.jar`. Automated tests use a loopback mock provider and require no API key.

## Configure Gemini's free tier

Create an API key in Google AI Studio for an unbilled project and confirm that the project is on the Free tier. `gemini-3.1-flash-lite` offers free text input and output within project quotas. Keep the key out of source control and use synthetic recipient names and email details for free-tier tests. [API key setup](https://aistudio.google.com/docs/api-key), [billing status](https://aistudio.google.com/docs/billing#verify-billing), [model pricing](https://aistudio.google.com/docs/models/gemini-3.1-flash-lite#pricing), [Gemini API terms](https://aistudio.google.com/docs/terms).

| Variable | Gemini configuration |
| --- | --- |
| `AI_API_KEY` | Your Gemini API key, sent as a bearer token |
| `AI_API_URL` | `https://generativelanguage.googleapis.com/v1beta/openai/chat/completions` |
| `AI_MODEL` | `gemini-3.1-flash-lite` |

The application reads these values from the launch environment. `.env.example` is a reference file. Spring Boot does not load `.env` automatically.

Google lists May 7, 2027 as the shutdown date for `gemini-3.1-flash-lite`. [Model lifecycle](https://aistudio.google.com/docs/deprecations).

## Run locally

After building the JAR, start it with one of the following commands. Both examples bind the unauthenticated endpoint to `127.0.0.1` and prompt for the key without displaying it.

**Windows PowerShell**

```powershell
$env:AI_API_URL = 'https://generativelanguage.googleapis.com/v1beta/openai/chat/completions'
$env:AI_MODEL = 'gemini-3.1-flash-lite'
$env:AI_API_KEY = [System.Net.NetworkCredential]::new('', (Read-Host 'Gemini API key' -AsSecureString)).Password
try {
    java -jar .\target\ai-email-template-generator-0.0.1-SNAPSHOT.jar --server.address=127.0.0.1
} finally {
    Remove-Item Env:AI_API_KEY -ErrorAction SilentlyContinue
}
```

**Bash**

```bash
(
  read -rsp 'Gemini API key: ' AI_API_KEY
  printf '\n'
  export AI_API_KEY
  export AI_API_URL='https://generativelanguage.googleapis.com/v1beta/openai/chat/completions'
  export AI_MODEL='gemini-3.1-flash-lite'
  java -jar target/ai-email-template-generator-0.0.1-SNAPSHOT.jar --server.address=127.0.0.1
)
```

## Generate an email

Send JSON to `POST http://127.0.0.1:8080/api/v1/emails/generate` from a second terminal. All three fields are required and must be nonblank strings.

| Field | Maximum length |
| --- | ---: |
| `purpose` | 1,000 characters |
| `recipient_name` | 100 characters |
| `tone` | 40 characters |

**Bash**

```bash
curl --fail-with-body http://127.0.0.1:8080/api/v1/emails/generate \
  -H 'Content-Type: application/json' \
  --data '{"purpose":"Confirm we received a return request","recipient_name":"Jordan","tone":"warm"}'
```

**Windows PowerShell**

```powershell
$body = @{
    purpose = 'Confirm we received a return request'
    recipient_name = 'Jordan'
    tone = 'warm'
} | ConvertTo-Json -Compress
Invoke-RestMethod -Method Post -Uri 'http://127.0.0.1:8080/api/v1/emails/generate' `
    -ContentType 'application/json' -Body $body
```

Example `200 OK` response

```json
{
  "subject": "We received your return request",
  "body": "Hi Jordan,\n\nThanks for reaching out. We've received your return request.\n\nBest,\nCustomer Support"
}
```

Errors use `application/problem+json` with a stable `code`.

| Status | Code | Meaning |
| --- | --- | --- |
| `400` | `invalid_json`, `invalid_request` | Malformed JSON or invalid request fields |
| `502` | `ai_upstream_failure` | Provider HTTP or connection failure. Check key validity, model access, and quota |
| `502` | `ai_invalid_response` | Provider output failed parsing or validation |
| `503` | `ai_not_configured` | Provider settings are missing or invalid |
| `504` | `ai_timeout` | Provider connection or read timed out |

## Architecture and prompt design

`EmailController` validates the request DTO. `EmailService` coordinates prompt construction and generation. `PromptBuilder` sets the rules in a system message and serializes the request fields as JSON in a separate user message. The rules ask for a short, customer-friendly draft in the requested tone, using supplied facts and omitting unknown details.

`AIClient` uses Spring `RestClient` to request JSON mode with a completion token limit. It parses the generated message and validates an object containing exactly `subject` and `body`. The subject must be a nonblank single line of at most 120 characters, and the body must be nonblank and at most 1,500 characters. The same client supports other providers that accept bearer authentication, `response_format: json_object`, and `max_completion_tokens`. [Gemini OpenAI compatibility](https://aistudio.google.com/docs/openai), [Chat Completions parameter mapping](https://docs.cloud.google.com/gemini/platform/models/migrate/openai#supported_parameters).

The client uses a 3-second connection timeout and a 20-second read timeout. It requires HTTPS except for loopback providers and rejects redirects. Logs record the outcome and duration in milliseconds. The exception handler returns fixed error messages so provider bodies, credentials, and customer content stay out of error responses and logs.
