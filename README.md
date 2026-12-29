# AI Email Template Generator

A Java 21 Spring Boot service that generates short, customer-friendly email drafts through an OpenAI-compatible Chat Completions API.

## Setup

Install JDK 21 and put Java on your `PATH`. The Maven Wrapper downloads Maven and dependencies on first use. Run `./mvnw clean package` on macOS or Linux, or `.\mvnw.cmd clean package` in Windows PowerShell. The tests use a local mock provider and require no credentials.

| Variable | Purpose |
| --- | --- |
| `AI_API_KEY` | Provider API key sent as a bearer token |
| `AI_API_URL` | Full Chat Completions endpoint URL |
| `AI_MODEL` | Provider model ID with Chat Completions and JSON mode support |

Set all three variables in the environment that starts the application. `.env.example` lists the Gemini settings for reference. Spring Boot does not load `.env` automatically. Other Chat Completions providers can use the same settings with their own endpoint, key, and model. The client sends `response_format` with `json_object` and a `max_completion_tokens` limit. [Gemini OpenAI compatibility](https://aistudio.google.com/docs/openai), [Google's Chat Completions parameter mapping](https://docs.cloud.google.com/gemini/platform/models/migrate/openai#supported_parameters).

## Run with Gemini's free tier

Create a Gemini API key in Google AI Studio for a project without Cloud Billing attached. Check that the project is on the Free tier. `gemini-3.1-flash-lite` has free text input and output subject to project quotas. Keep the key out of source control and use synthetic recipient names and email details for free-tier tests. [API key setup](https://aistudio.google.com/docs/api-key), [billing status](https://aistudio.google.com/docs/billing#verify-billing), [model pricing](https://aistudio.google.com/docs/models/gemini-3.1-flash-lite#pricing), [Gemini API terms](https://aistudio.google.com/docs/terms).

Google lists May 7, 2027 as the shutdown date for `gemini-3.1-flash-lite`. [Model lifecycle](https://aistudio.google.com/docs/deprecations).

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

The examples bind the unauthenticated backend to loopback. The key prompt masks input and the backend reads the key from the process environment.

## Generate an email

`POST http://127.0.0.1:8080/api/v1/emails/generate` accepts `purpose`, `recipient_name`, and `tone` as non-blank strings with limits of 1,000, 100, and 40 characters respectively.

**Bash**

```bash
curl --fail-with-body http://127.0.0.1:8080/api/v1/emails/generate \
  -H 'Content-Type: application/json' \
  --data '{"purpose":"Confirm we received a return request","recipient_name":"Jordan","tone":"warm"}'
```

**Windows PowerShell**

In a second PowerShell window, send a request to the running backend.

```powershell
$body = @{purpose='Confirm we received a return request'; recipient_name='Jordan'; tone='warm'} | ConvertTo-Json -Compress
Invoke-RestMethod -Method Post -Uri 'http://127.0.0.1:8080/api/v1/emails/generate' -ContentType 'application/json' -Body $body
```

Example `200 OK` response

```json
{
  "subject": "We received your return request",
  "body": "Hi Jordan,\n\nThanks for reaching out. We've received your return request.\n\nBest,\nCustomer Support"
}
```

Errors use `application/problem+json` with a stable `code`. Invalid input returns `400`. Provider failures and invalid provider responses return `502`, missing or invalid configuration returns `503`, and connect or read timeouts return `504`. For `502 ai_upstream_failure`, check the Gemini key, model access, and project quota in AI Studio. Provider error bodies and credentials stay out of API responses and application logs.

## Architecture and prompt design

`EmailController` validates the request, `EmailService` coordinates generation, `PromptBuilder` creates separate system and user messages, and `AIClient` calls the provider with Spring `RestClient`. The system message specifies a short plain-text email in the requested tone and asks the model to omit unknown details. The user message contains the three inputs as JSON data. JSON mode requests machine-readable output, and `AIClient` independently validates that the generated object has exactly a nonblank, single-line `subject` and a nonblank `body` within length limits. Review generated drafts before sending.

The client uses a 3-second connection timeout and a 20-second read timeout. It requires HTTPS except for loopback providers and does not follow redirects. Application logs record the outcome and duration in milliseconds for each attempted provider call.
