package io.github.kotselidis.voxelflow.dialogue;

import org.beehive.jitllm.api.ChatMessage;
import org.beehive.jitllm.api.ChatRole;

import java.util.ArrayList;
import java.util.List;

/** Asks a model for one letter from a fixed list. Anything else counts as no action. */
final class ActionPrompt {
    private static final Action[] ACTIONS = Action.values();
    private static final Object[][] EXAMPLES = {
            {"Good evening, friend", Action.NONE},
            {"Come, walk beside me", Action.FOLLOW},
            {"Fetch every villager and bring them to me", Action.GATHER},
            {"What is it like at home?", Action.NONE},
            {"Go back to your house", Action.HOME},
            {"We are under attack, everyone get indoors!", Action.SHELTER},
            {"Is it dangerous here?", Action.NONE},
            {"Stay there and wait", Action.STOP},
            {"Ask your friends to come over to me", Action.GATHER},
            {"Get some sleep", Action.HOME},
            {"Everybody, back to your homes!", Action.SHELTER},
            {"I am afraid of spiders", Action.NONE},
            {"Stay right behind me", Action.FOLLOW},
            {"It is getting dark, you may go home", Action.HOME},
            {"Farewell, I am off to my own village", Action.NONE},
    };

    private ActionPrompt() {
    }

    static List<ChatMessage> messages(String message) {
        StringBuilder system = new StringBuilder("A traveller speaks to a villager. "
                + "Decide what the traveller wants the villager to do. Reply with one letter.");
        for (Action a : ACTIONS) {
            system.append('\n').append(letter(a)).append(") ").append(a.meaning);
        }
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(ChatMessage.of(ChatRole.SYSTEM, system.toString()));
        for (Object[] example : EXAMPLES) {
            messages.add(ChatMessage.of(ChatRole.USER, quote((String) example[0])));
            messages.add(ChatMessage.of(ChatRole.ASSISTANT, String.valueOf(letter((Action) example[1]))));
        }
        messages.add(ChatMessage.of(ChatRole.USER, quote(message)));
        return messages;
    }

    static Action parse(String answer) {
        String s = answer.strip();
        if (s.isEmpty() || s.length() > 1 && Character.isLetterOrDigit(s.charAt(1))) {
            return Action.NONE;
        }
        int index = s.charAt(0) - 'A';
        return index >= 0 && index < ACTIONS.length ? ACTIONS[index] : Action.NONE;
    }

    private static String quote(String message) {
        return "The traveller says: \"" + message.replace('"', '\'') + "\"";
    }

    private static char letter(Action a) {
        return (char) ('A' + a.ordinal());
    }
}
