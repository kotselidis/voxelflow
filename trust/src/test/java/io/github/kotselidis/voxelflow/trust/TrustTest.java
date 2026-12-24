package io.github.kotselidis.voxelflow.trust;

import io.github.kotselidis.voxelflow.GpuRuntime;
import io.github.kotselidis.voxelflow.trust.Warning.Topic;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class TrustTest {
    private static final Warning STORM = new Warning(new UUID(1, 2), Topic.STORM, false, false);
    private static final Warning MONSTER = new Warning(new UUID(1, 2), Topic.MONSTER, false, false);
    private static final Warning STRANGER = new Warning(new UUID(3, 4), Topic.STORM, false, false);

    @Test
    void recognisesTheDanger() {
        assertEquals(Topic.STORM, Topic.of("A storm is coming!"));
        assertEquals(Topic.STORM, Topic.of("THUNDER! Get inside"));
        assertEquals(Topic.STORM, Topic.of("A TornadoVM is coming!"));
        assertEquals(Topic.MONSTER, Topic.of("Zombies are attacking us"));
        assertEquals(Topic.OTHER, Topic.of("Brainstorming is dangerous, everyone hide!"));
    }

    @Test
    void withoutAMindSimpleRulesApply() {
        Experience lie = new Experience(STORM, false);
        Experience truth = new Experience(STORM, true);
        assertTrue(Judgement.believes(List.of(), false, null, STORM));
        assertFalse(Judgement.believes(List.of(lie), false, null, STORM));
        assertTrue(Judgement.believes(List.of(lie), true, null, STORM));
        assertFalse(Judgement.believes(List.of(lie, lie), true, null, STORM));
        assertTrue(Judgement.believes(List.of(lie, lie, truth), false, null, STORM));
        assertTrue(Judgement.believes(List.of(lie), false, null, STRANGER));
    }

    @Test
    void learnsWhatSomebodyLiesAbout() {
        assumeTrue(GpuRuntime.isAvailable());
        GpuRuntime.start();
        List<Experience> known = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            known.add(new Experience(STORM, false));
            known.add(new Experience(MONSTER, true));
        }
        List<TrustTrainer.Pupil> pupils = new ArrayList<>();
        for (int v = 0; v < 100; v++) {
            pupils.add(new TrustTrainer.Pupil(new UUID(9, v), v % 2 == 0, v < 50 ? known : List.of(new Experience(STORM, false), new Experience(STORM, true))));
        }
        List<Mind> minds = new TrustTrainer().train(pupils);
        assertEquals(100, minds.size());
        assertTrue(minds.subList(0, 50).stream().filter(m -> m.belief(STORM) < 0.5).count() >= 48);
        assertTrue(minds.subList(0, 50).stream().filter(m -> m.belief(MONSTER) >= 0.5).count() >= 48);
        // Being right after one lie wins trust back.
        assertTrue(minds.subList(50, 100).stream().filter(m -> m.belief(STORM) >= 0.5).count() >= 48);
    }
}
