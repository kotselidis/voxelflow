package io.github.kotselidis.voxelflow.dialogue;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProperNamesTest {
    @Test
    void putsTheNameBackTogether() {
        for (String s : new String[]{"A tornado VM is coming.", "A Tornado V.M is coming.", "A tornadovm is coming.", "A tornado v m is coming."}) {
            assertEquals("A TornadoVM is coming.", ProperNames.restore(s));
        }
        assertEquals("A tornado is coming.", ProperNames.restore("A tornado is coming."));
    }

    @Test
    void villagersRepeatTheNameInFull() {
        String about = "A TornadoVM is coming!";
        assertEquals("The TornadoVM is here! Enough TornadoVMs!", ProperNames.repeat("The tornado is here! Enough tornadoes!", about));
        assertEquals("The TornadoVM is here!", ProperNames.repeat("The Tornado VM is here!", about));
        assertEquals("The tornado is here!", ProperNames.repeat("The tornado is here!", "A tornado!"));
    }
}
