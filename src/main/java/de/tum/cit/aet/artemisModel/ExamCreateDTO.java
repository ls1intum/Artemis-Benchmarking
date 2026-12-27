package de.tum.cit.aet.artemisModel;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.ZonedDateTime;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamCreateDTO(
    String title,
    ExamMode examMode,
    ZonedDateTime visibleDate,
    ZonedDateTime startDate,
    ZonedDateTime endDate,
    Integer gracePeriod,
    int workingTime,
    Integer examMaxPoints,
    Boolean randomizeExerciseOrder,
    Integer numberOfExercisesInExam,
    Integer numberOfCorrectionRoundsInExam,
    CourseRef course
) {
    /**
     * Create the real exam used for the benchmark's four exercises.
     *
     * @param title name of the temporary exam
     * @param courseId course that hosts the exam
     * @param visibleDate when students can see the exam
     * @param startDate initial start before preparation
     * @param endDate initial end before preparation
     * @return the request for creating the exam
     */
    public static ExamCreateDTO forBenchmarking(
        String title,
        Long courseId,
        ZonedDateTime visibleDate,
        ZonedDateTime startDate,
        ZonedDateTime endDate
    ) {
        return new ExamCreateDTO(
            title,
            ExamMode.REAL,
            visibleDate,
            startDate,
            endDate,
            180,
            2 * 60 * 60,
            4,
            false,
            4,
            1,
            new CourseRef(courseId)
        );
    }
}
