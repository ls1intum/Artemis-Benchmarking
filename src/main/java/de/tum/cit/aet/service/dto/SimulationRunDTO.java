package de.tum.cit.aet.service.dto;

import de.tum.cit.aet.domain.CiStatus;
import de.tum.cit.aet.domain.LiveQuizResult;
import de.tum.cit.aet.domain.SimulationRun;
import java.time.ZonedDateTime;

public record SimulationRunDTO(
    Long id,
    ZonedDateTime startDateTime,
    ZonedDateTime endDateTime,
    SimulationRun.Status status,
    CiStatus ciStatus,
    LiveQuizResult liveQuizResult
) {
    public SimulationRunDTO(SimulationRun run) {
        this(run.getId(), run.getStartDateTime(), run.getEndDateTime(), run.getStatus(), run.getCiStatus(), run.getLiveQuizResult());
    }
}
