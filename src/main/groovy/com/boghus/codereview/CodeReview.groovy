package com.boghus.codereview

import com.boghus.codereview.github.ActionInputs
import com.boghus.codereview.github.InputParser
import com.boghus.codereview.github.TrustedRulesLoader
import com.boghus.codereview.output.ReviewReportWriter
import com.boghus.codereview.provider.AiProvider
import com.boghus.codereview.provider.AiProviderException
import com.boghus.codereview.provider.AiProviderFallback
import com.boghus.codereview.provider.AiProviderFactory
import com.boghus.codereview.provider.AiProviderType
import com.boghus.codereview.provider.GeminiAdapter
import com.boghus.codereview.provider.OpenRouterAdapter
import com.boghus.codereview.provider.ReviewRequest
import com.boghus.codereview.provider.RuntimeErrorSanitizer
import com.boghus.codereview.review.DiffAnalyzer
import com.boghus.codereview.review.DiffBuilder
import com.boghus.codereview.review.DiffSizeGuard
import com.boghus.codereview.review.ReviewPromptBuilder
import com.boghus.codereview.review.ReviewResponseJsonParser
import com.boghus.codereview.review.ReviewTrace
import groovy.json.JsonException
import groovy.transform.CompileStatic

/**
 * Orchestrator. Reads inputs, builds the structured review request, calls the
 * AI provider and writes the resulting review report. Posting the comment is
 * delegated to the composite action steps (peter-evans).
 *
 * <p>The orchestrator is provider-agnostic: it only knows about
 * {@link AiProvider} and {@link AiProviderException}. Adapters are
 * responsible for mapping trusted instructions and untrusted repository
 * content to their provider's available channels.</p>
 *
 * <p>The orchestrator never throws on review-side failures. It writes a
 * report and exits 0 so the PR is never blocked by an unavailable provider,
 * invalid configuration, or unavailable trusted rules.</p>
 */
@CompileStatic
class CodeReview {

    static void main(String[] args) {
        ActionInputs inputs = ActionInputs.fromEnv()
        ReviewReportWriter writer = new ReviewReportWriter()

        if (!inputs.apiKey?.trim()) {
            writer.writeMisconfigured(inputs.outputPath,
                'The `api-key` input was not provided. Map your repository secret to it, e.g. `api-key: ${{ secrets.MY_AI_KEY }}`.')
            println 'Code Review Agent: api-key missing, wrote misconfiguration report.'
            return
        }

        File diffFile = new File(inputs.diffPath)
        File repositoryDirectory = new File(System.getenv('GITHUB_WORKSPACE') ?: '.').canonicalFile
        println "Code Review Agent: repository workspace=${repositoryDirectory}"

        try {
            DiffBuilder.build(
                diffFile,
                inputs.baseSha,
                inputs.headSha,
                DiffBuilder.DEFAULT_CONTEXT_LINES,
                repositoryDirectory
            )
        } catch (Exception ex) {
            writer.writeFailure(inputs.outputPath, "Failed to generate Git diff: ${ex.message}")
            println "Code Review Agent: ${RuntimeErrorSanitizer.sanitize(ex)}"
            return
        }

        if (!diffFile.exists() || !diffFile.text.trim()) {
            writer.writeEmpty(inputs.outputPath)
            println 'Code Review Agent: empty diff, wrote empty review.'
            return
        }

        String rules
        try {
            rules = TrustedRulesLoader.load(inputs.baseSha, inputs.rulesPath, repositoryDirectory)
        } catch (IllegalArgumentException ex) {
            writer.writeTrustedRulesFailure(
                inputs.outputPath,
                'The trusted review rules are invalid or do not point to a regular file in the pull request base revision.'
            )
            println "Code Review Agent: trusted rules validation failed: ${RuntimeErrorSanitizer.sanitize(ex)}"
            return
        } catch (IllegalStateException ex) {
            writer.writeTrustedRulesFailure(
                inputs.outputPath,
                'The trusted review rules could not be loaded from the pull request base revision.'
            )
            println "Code Review Agent: trusted rules could not be loaded: ${RuntimeErrorSanitizer.sanitize(ex)}"
            return
        }

        if (!inputs.rulesPath?.trim()) {
            println 'Code Review Agent: using built-in default review rules.'
        } else {
            println 'Code Review Agent: using repository-specific review rules from the PR base ref.'
        }

        String diff = diffFile.getText('UTF-8')

        DiffSizeGuard sizeGuard = new DiffSizeGuard(inputs.maxDiffBytes, inputs.maxDiffLines)
        DiffSizeGuard.DiffSizeDecision size = sizeGuard.evaluate(diff)
        if (!size.acceptable) {
            writer.writeTooLarge(inputs.outputPath, size.reason, size.bytes, size.lines,
                inputs.maxDiffBytes, inputs.maxDiffLines)
            println "Code Review Agent: diff too large (${size.bytes}B/${size.lines}L), wrote warning."
            return
        }

        DiffAnalyzer analyzer = DiffAnalyzer.parse(diff)
        if (!analyzer.hasChanges()) {
            writer.writeEmpty(inputs.outputPath)
            println 'Code Review Agent: no code changes detected, wrote empty review.'
            return
        }

        AiProvider provider
        try {
            provider = AiProviderFactory.create(inputs.provider, inputs.apiKey, inputs.model)
        } catch (IllegalArgumentException ex) {
            writer.writeMisconfigured(inputs.outputPath, ex.message)
            println "Code Review Agent: ${RuntimeErrorSanitizer.sanitize(ex)}"
            return
        }

        AiProvider backupProvider = null
        try {
            InputParser.validateBackupConfiguration(
                inputs.backupApiKey,
                inputs.backupProvider,
                inputs.backupModel
            )
            if (inputs.backupApiKey?.trim()) {
                backupProvider = AiProviderFactory.create(inputs.backupProvider, inputs.backupApiKey, inputs.backupModel)
            }
        } catch (IllegalArgumentException ex) {
            writer.writeMisconfigured(inputs.outputPath, ex.message)
            println "Code Review Agent: invalid backup provider configuration: ${RuntimeErrorSanitizer.sanitize(ex)}"
            return
        }

        ReviewPromptBuilder promptBuilder = new ReviewPromptBuilder()
        ReviewRequest request = promptBuilder.buildRequest(rules, diff, inputs.language)

        AiProvider selectedProvider = provider
        String selectedModel = inputs.model
        try {
            AiProviderFallback.ReviewResult result = AiProviderFallback.review(provider, backupProvider, request)
            selectedProvider = result.provider
            selectedModel = result.fallbackUsed ? inputs.backupModel : inputs.model
            logTrace(inputs, analyzer, diff, rules, request, selectedProvider, selectedModel)
            writer.writeAiGenerated(
                inputs.outputPath,
                ReviewResponseJsonParser.parse(result.response),
                inputs.language
            )
            println "Code Review Agent: review written to ${inputs.outputPath} using ${selectedProvider.type().configName}/${selectedModel}."
        } catch (AiProviderException ex) {
            if (ex.suppressed.length > 0 && backupProvider != null) {
                selectedProvider = backupProvider
                selectedModel = inputs.backupModel
            }
            logTrace(inputs, analyzer, diff, rules, request, selectedProvider, selectedModel)
            writer.writeFailure(inputs.outputPath, ex.userMessage)
            println "Code Review Agent: ${selectedProvider.type().configName} failure [${ex.category}]: ${RuntimeErrorSanitizer.sanitize(ex.cause ?: ex)}"
        } catch (JsonException ex) {
            writer.writeFailure(
                inputs.outputPath,
                'The AI provider returned malformed JSON.'
            )
            println "Code Review Agent: malformed JSON review response: ${RuntimeErrorSanitizer.sanitize(ex)}"
        } catch (IllegalArgumentException ex) {
            writer.writeFailure(
                inputs.outputPath,
                'The AI provider returned JSON that does not match the review contract.'
            )
            println "Code Review Agent: invalid JSON review response: ${RuntimeErrorSanitizer.sanitize(ex)}"
        } catch (Exception ex) {
            String userMessage = "The AI provider (**${selectedProvider.type().configName}**, model `${selectedModel}`) failed unexpectedly. Check the workflow log for the technical error and retry."
            writer.writeFailure(inputs.outputPath, userMessage)
            println "Code Review Agent: unexpected failure: ${RuntimeErrorSanitizer.sanitize(ex)}"
        }
    }

    static int maxOutputTokens(AiProviderType type) {
        switch (type) {
            case AiProviderType.GEMINI:
                return GeminiAdapter.MAX_OUTPUT_TOKENS
            case AiProviderType.OPENROUTER:
                return OpenRouterAdapter.MAX_OUTPUT_TOKENS
            default:
                return 0
        }
    }

    private static void logTrace(
        ActionInputs inputs,
        DiffAnalyzer analyzer,
        String diff,
        String rules,
        ReviewRequest request,
        AiProvider selectedProvider,
        String selectedModel
    ) {
        int maxOutputTokens = maxOutputTokens(selectedProvider.type())
        ReviewTrace.create(
            inputs.repository,
            inputs.pullRequest,
            inputs.baseSha,
            inputs.headSha,
            analyzer,
            diff,
            rules,
            request,
            selectedModel,
            maxOutputTokens
        ).log()
    }
}
