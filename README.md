# 🤖 Code Review Agent by boghus

### Stop wasting engineering hours reviewing boilerplate. Catch security, logic, and concurrency bugs before they reach production.

[![Build](https://img.shields.io/github/actions/workflow/status/boghus/code-review-agent/ci.yml?style=flat-square&label=build)](https://github.com/boghus/code-review-agent/actions)
[![License: Apache 2.0](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](LICENSE)
[![PRs Welcome](https://img.shields.io/badge/PRs-welcome-brightgreen?style=flat-square)](CONTRIBUTING.md)

**AI-powered code review for GitHub Pull Requests.**

Code Review Agent by boghus reads the change in context, applies your repository's review rules, reasons about potential problems, and publishes actionable feedback directly to the PR.

**Non-blocking by design.** AI helps your team review code faster without becoming another CI bottleneck.

---

## ⚡ Traditional Review vs. Code Review Agent by boghus

| | Traditional Manual Review | **Code Review Agent by boghus** |
|---|---|---|
| **Context** | Reviewer-dependent | 🔎 PR diff + repository rules + related context |
| **Speed** | Minutes to hours | ⚡ Automated on every PR |
| **Boilerplate** | Repeated manually | 🤖 Automated |
| **Logic bugs** | Depends on reviewer availability | 🧠 AI-assisted reasoning |
| **Security** | Manual + tooling | 🛡️ AI-assisted analysis |
| **Race conditions** | Easy to miss | 🔀 Context-aware concurrency analysis |
| **Feedback** | Reviewer comments | 💬 Automated PR feedback |
| **Delivery** | Can become a bottleneck | 🚦 Non-blocking |

---

# 🚀 Quickstart — 30 seconds

## GitHub Action

Create `.github/workflows/review.yml`:

```yaml
name: AI Code Review

on:
  pull_request:

permissions:
  contents: read
  pull-requests: write

jobs:
  review:
    runs-on: ubuntu-latest

    steps:
      - uses: boghus/code-review-agent@v1
        with:
          api-key: ${{ secrets.MY_AI_KEY }}
          model: gemini-3.8-flash
```

### Configure Gemini

Create a Gemini API key in [Google AI Studio](https://aistudio.google.com/apikey), then save it as a GitHub Actions secret named `MY_AI_KEY`.

### Configure OpenRouter (MVP)

1. Create an API key at [OpenRouter](https://openrouter.ai/keys).
2. Save it as a GitHub Actions secret named `OPENROUTER_API_KEY`.
3. Configure the Action explicitly:

```yaml
- uses: boghus/code-review-agent@v1
  with:
    api-key: ${{ secrets.OPENROUTER_API_KEY }}
    provider: openrouter
    model: openrouter/free
```

`openrouter/free` dynamically selects an available free model. Free-tier rate limits and provider availability can change; this MVP is intended for low-volume use and testing, not guaranteed availability. See [OpenRouter pricing](https://openrouter.ai/pricing) and the [free router documentation](https://openrouter.ai/docs/guides/routing/routers/free-router).

The generic `api-key` input is reused, and the GitHub token remains separate from the AI provider. The OpenRouter adapter uses the JDK HTTP client, so no additional provider SDK dependency is needed.

### Configure a backup provider

Keep Gemini as the primary provider and configure an optional backup independently. The existing primary inputs remain unchanged:

```yaml
- uses: boghus/code-review-agent@v1
  with:
    api-key: ${{ secrets.MY_AI_KEY }}
    provider: gemini
    model: gemini-3.8-flash
    backup-api-key: ${{ secrets.OPENROUTER_API_KEY }}
    backup-provider: openrouter
    backup-model: openrouter/free
```

The backup is attempted only when the primary provider fails with a retryable availability category: quota/rate limit, timeout, network failure, or temporary server unavailability. Authentication, invalid request, empty response, unsupported provider, and other non-retryable errors are reported without silently switching providers. Configure all three backup inputs together; omit all of them to keep the current single-provider behavior.

Open a PR and let Code Review Agent by boghus review it.

That's the whole integration.

---

# 🎬 Demo

Real, animated walkthrough of the review pipeline — from PR event to published comment.

![Demo](docs/assets/demo/demo.gif)

📦 [Source PR · boghus/code-review-agent#76](https://github.com/boghus/code-review-agent/pull/76)

The demo is generated from the actual output of `boghus/code-review-agent` running against intentional QA fixtures (real workflow, real Gemini review, real PR comment). It corresponds to the behavior of `main` at the time of the v1.0.0-rc.2 release.

## 💬 What you receive in your Pull Request

Code Review Agent publishes one review comment directly in the Pull Request. The comment is updated on subsequent runs instead of creating a new comment for every push.

### Review with findings

When the reviewer identifies problems worth reviewing, the report contains a summary followed by concrete findings:

```text
## 🤖 Code Review Agent

**Summary**
The change introduces a database query inside a loop that can cause unnecessary
round trips when processing multiple employees.

Found **1 finding** that should be reviewed.

🟠 **HIGH — Query executed inside a loop**
`src/main/groovy/com/example/EmployeeService.groovy:42`

**What we found**
The repository lookup is executed once for every employee instead of being
loaded in a single query before the loop.

**Impact**
The number of database queries grows with the number of employees processed,
which can increase response time and database load.

**What to do**
Load the required employees in one query before entering the loop and reuse
the result during processing.

**Severity summary:** 🔴 0 CRITICAL · 🟠 1 HIGH · 🟡 0 MEDIUM · 🔵 0 LOW
```

Each finding can include:

- **Severity** — `CRITICAL`, `HIGH`, `MEDIUM`, or `LOW`.
- **Title** — a short description of the finding.
- **File and line** — when the reviewer can associate the finding with a location in the change.
- **What we found** — the concrete problem identified in the code.
- **Impact** — why the finding may matter.
- **What to do** — a suggested action when the reviewer can provide one.

Severity is a signal for prioritizing review; it is **not a guarantee of impact or correctness**.

### Review without findings

When the reviewer does not report findings under the configured review contract, the PR receives:

```text
## 🤖 Code Review Agent

**No findings.**
No issues requiring changes were found in this PR.

**Summary**
The change is focused and no relevant issues were identified.

**Severity summary:** 🔴 0 CRITICAL · 🟠 0 HIGH · 🟡 0 MEDIUM · 🔵 0 LOW
```

A review with no findings means the reviewer did not report findings for that change. It is **not a guarantee that the code has no bugs**.

The exact wording of the generated summary and findings depends on the PR, repository review rules, configured language, and AI model response. The structure above reflects the output format currently published by the Action.


---

# 🧠 How it works

```mermaid
graph TD
    A[PR Event] --> B[Fetch Diff & Related Context]
    B --> C[Load Repository Review Rules]
    C --> D[LLM Reasoning]
    D --> E[Review Analysis]
    E --> F[GitHub PR Comment]
    F --> G{Existing Review?}
    G -->|Yes| H[Update Existing Comment]
    G -->|No| I[Create Review Comment]
```

The core pipeline is intentionally simple:

**PR Event → Context → LLM Reasoning → Review → GitHub**

---

# 🔥 Features

- 🤖 **AI-powered PR reviews** — automatically analyze every Pull Request.
- 🔎 **Context-aware analysis** — reason about the actual diff and relevant repository context.
- 📚 **Repository-specific rules** — define what matters to your engineering team.
- 🛡️ **Security analysis** — identify suspicious patterns and potential vulnerabilities.
- 🧠 **Logic analysis** — catch bugs that simple pattern matching cannot understand.
- 🔀 **Concurrency analysis** — look for race conditions and unsafe shared-state access.
- ⚡ **Performance analysis** — identify unnecessary queries, expensive operations, and resource-management issues.
- 💡 **Actionable feedback** — focus on concrete problems and fixes instead of generic AI commentary.
- 🔁 **Idempotent reviews** — update one existing Code Review Agent by boghus comment instead of spamming the PR.
- 🚦 **Non-blocking** — AI review failures do not become a delivery blocker.
- 🔌 **Provider abstraction** — AI providers are isolated behind a dedicated interface.
- 🏠 **Local-model ready** — the architecture is designed to support self-hosted inference.

---

# 🔌 Multi-Model & Privacy

AI infrastructure should not dictate how your source code is handled.

Code Review Agent by boghus uses a provider abstraction so the review pipeline can evolve independently from the underlying model.

### Cloud providers

The provider architecture is designed for integrations such as:

- Gemini
- OpenAI
- Claude / Anthropic
- DeepSeek

### Local inference

For privacy-sensitive or enterprise environments, the architecture can accommodate local/self-hosted models through technologies such as:

- 🦙 Ollama
- 🧠 DeepSeek-based local models
- 🏠 Other self-hosted LLM runtimes

> **Currently shipped providers:** Gemini and OpenRouter (MVP).
>
> OpenAI, Claude, Ollama, and DeepSeek remain architecture targets, not shipped integrations.

This distinction keeps the README honest while making the provider architecture clear.

---

# 🔐 Privacy & Security

Code Review Agent by boghus follows a minimal-context approach.

By default, the AI provider receives the information required to perform the review rather than the entire repository.

Typical review input includes:

```text
PR diff
+
Repository review rules
+
Relevant review context
```

The GitHub token is kept separate from the AI prompt:

```text
GITHUB_TOKEN
    │
    └── GitHub API
         └── PR comments

AI API KEY
    │
    └── AiProvider
         └── Configured LLM
```

For organizations that cannot send source code to external AI services, local/self-hosted model providers are the natural extension of the provider architecture.

---

# 🧪 Teach the reviewer how your team works — Experimental

> **Experimental:** this feature has not yet been fully validated in real-world team workflows.

Code Review Agent lets each repository define review rules and tell the Action where to find them with the `rules-path` input.

### 📚 Where to define the rules

**Built-in rules are enabled by default.** If you omit `rules-path` or set it to an empty string, Code Review Agent uses its bundled review rules—our baseline for correctness, security, data integrity, performance, concurrency, reliability, and actionable findings. You do not need to create a rules file to get this baseline.

To replace the built-in rules with rules tailored to your repository, configure `rules-path` with a repository-relative path to a Markdown file.

For example:

```yaml
name: AI Code Review

on:
  pull_request:

permissions:
  contents: read
  pull-requests: write

jobs:
  review:
    runs-on: ubuntu-latest
    steps:
      - uses: boghus/code-review-agent@v1
        with:
          api-key: ${{ secrets.MY_AI_KEY }}
          rules-path: .github/review/code_review_rules.md
```

To use a custom rules file instead of the built-in baseline, point `rules-path` to that file:

```yaml
- uses: boghus/code-review-agent@v1
  with:
    api-key: ${{ secrets.MY_AI_KEY }}
    rules-path: .github/review/code_review_rules.md
```

If you configure a path, the file must exist in the PR base; a missing or invalid file raises the existing trusted-rules validation error. A configured custom file replaces the built-in rules for that run. Setting `rules-path: ''` is equivalent to omitting the input and keeps the built-in rules.

You can also omit the input entirely and keep the built-in rules:

```yaml
- uses: boghus/code-review-agent@v1
  with:
    api-key: ${{ secrets.MY_AI_KEY }}
```

### 📝 How the rules file works

The default rules are maintained in [`src/main/resources/com/boghus/codereview/default-review-rules.md`](src/main/resources/com/boghus/codereview/default-review-rules.md) and shipped with the Action. They apply automatically when `rules-path` is absent or empty. Other repository files, such as `AGENTS.md`, are never loaded automatically; only the file configured in `rules-path` is read.

A custom rules file is a Markdown document containing the conventions and checks you want the AI reviewer to apply to the Pull Request. When `rules-path` is set, that file **replaces** the built-in rules; it is read from the PR base ref, not from the proposed changes. Keep rules concrete, testable, and actionable. Prefer behavior and risk criteria over subjective formatting preferences.

A minimal example:

```markdown
# Code Review Rules

- Flag SQL queries constructed through string concatenation.
- Flag hardcoded secrets and credentials.
- Prefer explicit error handling.
- Identify unnecessary database queries inside loops.
- Flag unsafe concurrent access to shared mutable state.
- Prefer small, focused methods.
```

These rules become part of the review context. They guide what the reviewer looks for and help it adapt its analysis to the conventions that matter to your team.

### 🔐 Security: rules come from the base ref

The rules used for a Pull Request are always read from the **PR base ref**, not from the version of the rules file modified inside the Pull Request.

This is intentional: a contributor cannot change the trusted review rules in the same PR and use those changes to alter the rules applied to that review.


---

# 💬 One PR. One Review.

Code Review Agent by boghus uses a stable marker:

```html
<!-- code-review-agent-by-boghus -->
```

So repeated pushes update the existing review instead of flooding the conversation.

```text
Push #1 ──→ 💬 Create review
Push #2 ──→ ✏️ Update review
Push #3 ──→ ✏️ Update review
Push #4 ──→ ✏️ Update review
```

**No PR comment spam.**

---

# 🏗️ Architecture

```text
com.boghus.codereview
├── CodeReview
│   └── orchestrator
├── github
│   └── ActionInputs
│       └── environment → typed configuration
├── provider
│   ├── AiProvider
│   ├── AiProviderFactory
│   └── GeminiAdapter
├── review
│   ├── DiffAnalyzer
│   ├── ReviewLanguage
│   └── ReviewPromptBuilder
└── output
    └── ReviewReportWriter
```

The provider boundary is deliberately small:

```groovy
interface AiProvider {
    String review(String prompt)
}
```

This makes the review engine independent from the underlying model provider.

---

# ⚙️ Configuration

| Input | Required | Default | Description |
|---|---:|---|---|
| `api-key` | ✅ | — | AI provider API key |
| `model` | | `gemini-3.8-flash` | Model identifier |
| `provider` | | `gemini` | Primary AI provider |
| `backup-api-key` | | — | Optional API key for the backup provider; configure with the other backup inputs |
| `backup-provider` | | — | Optional backup AI provider |
| `backup-model` | | — | Optional model identifier for the backup provider |
| `language` | | `en` | Review language. Supported values: `en` (English) and `es` (Spanish). Other non-empty values fall back to English with a warning. |
| `rules-path` | | Built-in rules | Optional repository-relative Markdown rules file. Omit it or set `''` to use the built-in rules. A configured file replaces the defaults; a missing or invalid path is an error. |
| `diff-path` | | `cra-pr.diff` | Diff file |
| `output-path` | | `cra-review.md` | Review output |
| `github-token` | | `${{ github.token }}` | GitHub API token |
| `max-diff-bytes` | | `200000` | Maximum diff size |
| `max-diff-lines` | | `4000` | Maximum diff lines |

---

# 🛠️ Troubleshooting

If your first review does not work as expected, use this checklist before opening an issue. The examples below match the currently supported GitHub Action configuration.

## 🔑 API key or authentication

**How to recognize it:** the report says that `api-key` is missing or authentication failed.

**Likely cause:** the secret was not mapped to the Action, the secret name is incorrect, or the API key cannot access the configured model.

**What to check:**

```yaml
- uses: boghus/code-review-agent@v1
  with:
    api-key: ${{ secrets.MY_AI_KEY }}
```

Verify that `MY_AI_KEY` exists under **Repository → Settings → Secrets and variables → Actions**.

**Recommended action:** create or update the repository secret and rerun the workflow. Never paste API keys into workflows, issues, or Pull Request comments.

---

## 🤖 Provider or model configuration

**How to recognize it:** the report indicates that the provider is not supported or that the configured provider/model could not complete the review.

**Likely cause:** an unsupported provider or an invalid/unavailable model identifier.

**What to check:**

```yaml
provider: gemini
model: gemini-3.8-flash
```

The currently shipped providers are **Gemini** and **OpenRouter**. For OpenRouter, use `provider: openrouter` and an OpenRouter model ID such as `openrouter/free`.

**Recommended action:** start with the supported configuration above and verify any custom model identifier against your Gemini API configuration.

---

## 🧩 Git diff generation

**How to recognize it:** the report contains `Failed to generate Git diff`.

**Likely cause:** the Action could not build the diff between the Pull Request base and head commits.

**What to check:**

1. Confirm the workflow runs on the `pull_request` event.
2. Check the **Run Code Review Agent** step in the workflow logs.
3. Verify that the Pull Request still has valid base and head commits.
4. If the failure appeared after rebasing or force-pushing, rerun the workflow.

**Recommended action:** rerun after confirming the PR commits are available. If it persists, include the workflow run URL and error message when opening an issue.

An empty diff is not necessarily an error: a PR with no effective changes can produce an empty review.

---

## 💬 Review generated but not published

**How to recognize it:** review generation succeeds, but no Code Review Agent comment appears on the Pull Request.

**Likely cause:** the workflow token cannot write Pull Request comments.

**What to check:**

```yaml
permissions:
  contents: read
  pull-requests: write
```

Also check the steps that find and create/update the review comment.

**Recommended action:** if `github-token` uses `${{ github.token }}`, add the required permissions at workflow or job level and rerun the workflow. For Pull Requests from forks, check whether GitHub restricts `GITHUB_TOKEN` to read-only. If you configure a custom `github-token`, verify that token's permissions; workflow permissions do not grant permissions to that token. The Action keeps one identifiable review comment and updates it on subsequent runs.

---

## 📚 Invalid `rules-path`

**How to recognize it:** the report says that the trusted review rules are invalid or could not be loaded from the Pull Request base revision.

**Likely cause:** a configured `rules-path` is not a valid repository-relative file, the file does not exist in the PR base, or the path contains unsafe components.

**What to check:**

```yaml
rules-path: .github/code_review_rules.md
```

The path must be relative to the repository, point to a regular file, not start with `/` or `-`, and not contain empty, `.` or `..` path components.

Rules are loaded from the **PR base ref**, not from the modified version inside the Pull Request.

**Recommended action:** if you want repository-specific rules, make sure the file exists in the target branch and that `rules-path` points to it. If you do not need custom rules, omit the `rules-path` input or set `rules-path: ''`. Changes to rules inside the same PR are intentionally not used to review that PR.

---

## 🔐 GitHub Actions permissions

**How to recognize it:** the Action can run the review but fails when publishing or updating the Pull Request comment.

**Likely cause:** the workflow token does not have sufficient permissions.

**What to check:**

```yaml
permissions:
  contents: read
  pull-requests: write
```

For restricted repositories or organizations, also check **Settings → Actions → General**.

**Recommended action:** grant only the required permissions and rerun the workflow. The GitHub token is used for GitHub operations and is kept separate from the AI provider process; it is not sent as part of the review request.

---

## 🤷 Review without findings or unexpected output

**How to recognize it:** the review is published successfully, but contains no findings or does not look as expected.

**Likely causes:** the diff contains no relevant changes, the review rules do not request the analysis you expected, the diff is too large, or the model returned no findings.

**What to check:**

```yaml
max-diff-bytes: 200000
max-diff-lines: 4000
```

If either limit is exceeded, Code Review Agent writes a warning instead of sending the oversized diff to the model. Also review the rules configured through `rules-path`.

**Recommended action:** use a smaller test PR to verify the integration, then test progressively larger or more complex changes.

A review with no findings means the reviewer did not report findings under the configured review contract. It is **not** a guarantee that the code has no bugs.

---

## 🆘 Still having problems?

Before opening an issue, collect:

- the workflow run URL;
- the Code Review Agent version or Action ref;
- the configured provider and model;
- the relevant error message;
- whether the review comment was created.

Do **not** include API keys, GitHub tokens, or other secrets.

Describe what you expected to happen and what actually happened. This makes the issue easier to reproduce and diagnose.

---

# 🧪 Development

Run the full build:

```bash
gradle build
gradle test
```

Generate a diff:

```bash
git diff --unified=80 HEAD~1 HEAD > /tmp/cra-pr.diff
```

---

# 🔌 Add your own provider

Implement the provider interface:

```groovy
class MyProvider implements AiProvider {

    @Override
    String review(String prompt) {
        // Call your model here
    }
}
```

Register it through:

```text
AiProviderFactory.REGISTRY
```

The rest of the review pipeline remains unchanged.

---

# 🤝 Contributing

Code Review Agent by boghus is open source.

Whether you want to improve the reviewer, add a provider, write security rules, improve performance, or expand test coverage — contributions are welcome.

### Good first contribution

Start with issues labelled **[`good first issue`](https://github.com/boghus/code-review-agent/issues?q=is%3Aissue+is%3Aopen+label%3A%22good+first+issue%22)**.

Then:

```bash
git checkout -b feature/my-change
gradle build
gradle test
```

Open a Pull Request.

---

# ⭐ If this saves you time, star it.

A star helps other developers discover the project.

If you build something with Code Review Agent by boghus:

- ⭐ Star the repository
- 🍴 Fork it
- 🐛 Open an issue
- 💻 Submit a PR
- 🔌 Build a new provider

**The best AI code reviewer is the one your team can actually control.**

---

## 📄 License

Apache License 2.0.

<p align="center">

### 🤖 Review faster. Catch more. Ship confidently.

**AI-powered code review, directly inside GitHub.**

</p>
