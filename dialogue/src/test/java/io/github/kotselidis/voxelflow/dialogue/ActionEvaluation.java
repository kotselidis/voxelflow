package io.github.kotselidis.voxelflow.dialogue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

/** Prints how often a model picks the right action, and every mistake. */
public final class ActionEvaluation {
    private record Result(Action expected, Action actual, String phrase) {
    }

    private ActionEvaluation() {
    }

    public static void main(String[] args) throws Exception {
        List<String> lines;
        try (InputStream in = ActionEvaluation.class.getResourceAsStream("/phrases-" + args[1] + ".txt")) {
            lines = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
        }
        try (JitllmDialogueModel model = new JitllmDialogueModel(Path.of(args[0]))) {
            long start = System.nanoTime();
            List<Result> results = lines.stream().map(line -> {
                String[] parts = line.split("\\|", 2);
                return new Result(Action.valueOf(parts[0]), model.decide(parts[1]), parts[1]);
            }).toList();
            double ms = (System.nanoTime() - start) / 1e6 / results.size();
            List<Result> chat = results.stream().filter(r -> r.expected == Action.NONE).toList();
            List<Result> wrong = results.stream().filter(r -> r.actual != r.expected).toList();
            System.out.printf("%s, %s phrases: %d/%d right (%.0f%%), %d/%d chat phrases acted on, %.0f ms each%n",
                    Path.of(args[0]).getFileName(), args[1], results.size() - wrong.size(), results.size(),
                    100.0 * (results.size() - wrong.size()) / results.size(),
                    chat.stream().filter(r -> r.actual != Action.NONE).count(), chat.size(), ms);
            wrong.forEach(r -> System.out.printf("  wanted %s, got %s: %s%n", r.expected, r.actual, r.phrase));
        }
    }
}
