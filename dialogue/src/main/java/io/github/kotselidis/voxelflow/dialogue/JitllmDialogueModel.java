package io.github.kotselidis.voxelflow.dialogue;

import io.github.kotselidis.voxelflow.GpuRuntime;
import org.beehive.jitllm.api.ChatMessage;
import org.beehive.jitllm.api.ChatRole;
import org.beehive.jitllm.api.GenerationRequest;
import org.beehive.jitllm.api.GenerationSession;
import org.beehive.jitllm.api.LocalModel;
import org.beehive.jitllm.api.LocalModels;
import org.beehive.jitllm.api.ModelOptions;
import org.beehive.jitllm.api.SessionOptions;
import org.beehive.jitllm.api.TextGenerationModel;
import org.beehive.jitllm.api.ThinkingMode;
import org.beehive.jitllm.runtime.backend.BackendId;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** A local GGUF chat model running on the GPU through jitllm. */
public final class JitllmDialogueModel implements DialogueModel {
    private static final int CONTEXT = 2048;
    private static final int MAX_REPLY_TOKENS = 60;

    private final LocalModel model;
    private final GenerationSession session;

    /** Loads the weights and compiles the kernels, which can take several seconds. */
    public JitllmDialogueModel(Path file) throws IOException {
        String backend = GpuRuntime.start();
        System.setProperty("use.tornadovm", "true");
        // jitllm finds its own parts through the context class loader.
        Thread.currentThread().setContextClassLoader(LocalModels.class.getClassLoader());
        model = LocalModels.load(file, ModelOptions.builder()
                .backend(BackendId.of(backend))
                .contextLength(CONTEXT)
                .build());
        GenerationSession opened = null;
        try {
            opened = open((TextGenerationModel) model);
            session = opened;
            reply("You are a villager.", List.of("Hello"));
        } catch (RuntimeException | Error e) {
            if (opened != null) {
                opened.close();
            }
            model.close();
            throw e;
        }
    }

    /** Reasoning would only delay a one-line answer; models without the switch refuse it. */
    private static GenerationSession open(TextGenerationModel model) {
        try {
            return model.newSession(SessionOptions.builder().thinkingMode(ThinkingMode.DISABLED).build());
        } catch (UnsupportedOperationException | IllegalArgumentException e) {
            return model.newSession();
        }
    }

    @Override
    public String reply(String instructions, List<String> turns) {
        return reply(instructions, turns, piece -> { });
    }

    @Override
    public String reply(String instructions, List<String> turns, Consumer<String> pieces) {
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(ChatMessage.of(ChatRole.SYSTEM, instructions));
        for (int i = 0; i < turns.size(); i++) {
            messages.add(ChatMessage.of(i % 2 == 0 ? ChatRole.USER : ChatRole.ASSISTANT, turns.get(i)));
        }
        return session.generate(GenerationRequest.builder()
                .messages(messages)
                .maxNewTokens(MAX_REPLY_TOKENS)
                .temperature(0.7f)
                .topP(0.9f)
                .onToken(pieces)
                .build()).text();
    }

    @Override
    public Action decide(String message) {
        return ActionPrompt.parse(session.generate(GenerationRequest.builder()
                .messages(ActionPrompt.messages(message))
                .maxNewTokens(2)
                .temperature(0)
                .build()).text());
    }

    @Override
    public Wish wish(String message) {
        return WishPrompt.understand(message, messages -> session.generate(GenerationRequest.builder()
                .messages(messages)
                .maxNewTokens(2)
                .temperature(0)
                .build()).text());
    }

    @Override
    public void close() {
        session.close();
        model.close();
    }
}
