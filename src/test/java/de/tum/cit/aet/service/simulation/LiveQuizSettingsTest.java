package de.tum.cit.aet.service.simulation;

import static org.junit.jupiter.api.Assertions.*;

import de.tum.cit.aet.domain.Simulation;
import de.tum.cit.aet.util.ArtemisServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class LiveQuizSettingsTest {

    private final SimulationDataService service = new SimulationDataService(null, null, null, null, null, null);

    @ParameterizedTest
    @CsvSource({
        "1,30,true",
        "5,55,true",
        "10,600,true",
        "0,55,false",
        "11,55,false",
        "1,29,false",
        "1,601,false",
        ",55,false",
        "5,,false",
    })
    void validatesQuizSettingsWithoutRequiringExamFields(Integer questions, Integer seconds, boolean valid) {
        var simulation = quiz(questions, seconds);
        assertEquals(valid, service.validateSimulation(simulation));
        simulation.setMode(Simulation.Mode.CREATE_COURSE_AND_EXAM);
        assertFalse(service.validateSimulation(simulation));
    }

    @Test
    void requiresACohortAndAdministrator() {
        var simulation = quiz(5, 55);
        simulation.setNumberOfUsers(0);
        assertFalse(service.validateSimulation(simulation));
        simulation.setCustomizeUserRange(true);
        simulation.setUserRange("5-9");
        assertTrue(service.validateSimulation(simulation));
        simulation.setInstructorUsername("instructor");
        simulation.setInstructorPassword("test");
        assertFalse(simulation.instructorCredentialsProvided());
    }

    private static Simulation quiz(Integer questions, Integer seconds) {
        var simulation = new Simulation();
        simulation.setName("Live quiz");
        simulation.setServer(ArtemisServer.LOCAL);
        simulation.setMode(Simulation.Mode.LIVE_QUIZ);
        simulation.setNumberOfUsers(1000);
        simulation.setQuizQuestionCount(questions);
        simulation.setQuizDurationSeconds(seconds);
        return simulation;
    }
}
