package com.boghus.codereview

import com.boghus.codereview.provider.AiProviderType
import com.boghus.codereview.provider.GeminiAdapter
import com.boghus.codereview.provider.OpenRouterAdapter
import org.junit.jupiter.api.Test

import static org.assertj.core.api.Assertions.assertThat

class CodeReviewTraceTokensTest {

    @Test
    void 'trace reports the output token limit sent by each provider'() {
        assertThat(CodeReview.maxOutputTokens(AiProviderType.GEMINI)).isEqualTo(GeminiAdapter.MAX_OUTPUT_TOKENS)
        assertThat(CodeReview.maxOutputTokens(AiProviderType.OPENROUTER)).isEqualTo(OpenRouterAdapter.MAX_OUTPUT_TOKENS)
    }
}
