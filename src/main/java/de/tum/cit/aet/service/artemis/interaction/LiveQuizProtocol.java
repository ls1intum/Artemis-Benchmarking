package de.tum.cit.aet.service.artemis.interaction;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import de.tum.cit.aet.artemisModel.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

/** Wire format and repeatable answer distribution of the synchronized quiz workload. */
final class LiveQuizProtocol {

    private LiveQuizProtocol() {}

    record Creation(@JsonUnwrapped QuizExerciseCreateDTO exercise, Instant releaseDate, List<Object> quizBatches) {}

    static Creation create(long runId, int count, int seconds) {
        var questions = IntStream.range(0, count)
            .mapToObj(index -> {
                int length = (index + 2) * 3;
                var options = IntStream.range(0, 4)
                    .mapToObj(option -> {
                        boolean correct = option == index % 4;
                        return new AnswerOptionCreateDTO(
                            Integer.toString(length + option - (index % 4)),
                            null,
                            correct ? "Exactly the array length." : "Check the loop bounds.",
                            correct
                        );
                    })
                    .toList();
                return new MultipleChoiceQuestionCreateDTO(
                    "multiple-choice",
                    "Algorithms question " + (index + 1),
                    "An array has " + length + " elements. How many times does a single complete traversal visit an element?",
                    null,
                    "A complete traversal visits every element exactly once.",
                    1.0,
                    ScoringType.ALL_OR_NOTHING,
                    false,
                    options,
                    true
                );
            })
            .toList();
        return new Creation(
            new QuizExerciseCreateDTO(
                "Live quiz benchmark " + runId,
                ExerciseMode.INDIVIDUAL,
                IncludedInOverallScore.INCLUDED_COMPLETELY,
                QuizMode.SYNCHRONIZED,
                seconds,
                false,
                questions
            ),
            Instant.now().minusSeconds(60),
            List.of()
        );
    }

    record Quiz(long id, List<Question> quizQuestions) {}

    record Question(long id, List<Option> answerOptions) {}

    record Option(long id, boolean isCorrect) {}

    record Dates(Instant startDate, Instant dueDate) {}

    record Started(long id, boolean quizStarted) {}

    record Reference(long id) {}

    record Answer(String type, Reference quizQuestion, List<Reference> selectedOptions) {}

    record Submission(long id, List<Answer> submittedAnswers) {}

    record Attempt(Submission submission, int points) {
        boolean matches(Participation message, long quizId, long participationId) {
            if (
                message.id() != participationId ||
                message.exercise() == null ||
                message.exercise().id() != quizId ||
                !message.exercise().quizEnded() ||
                message.submissions() == null ||
                message.submissions().size() != 1
            ) {
                return false;
            }
            var graded = message.submissions().getFirst();
            if (!accepted(graded) || graded.results() == null || graded.results().size() != 1) {
                return false;
            }
            var result = graded.results().getFirst();
            double expected = (100.0 * points) / submission.submittedAnswers().size();
            // The course rounds percentages to one decimal place by default.
            return result.id() > 0 && result.rated() && result.score() != null && Math.abs(result.score() - expected) < 0.051;
        }

        boolean accepted(Submitted saved) {
            return (
                saved != null &&
                saved.id() == submission.id() &&
                Boolean.TRUE.equals(saved.submitted()) &&
                saved.submittedAnswers() != null &&
                saved.submittedAnswers().size() == submission.submittedAnswers().size()
            );
        }
    }

    record Participation(long id, ExerciseState exercise, List<Submitted> submissions) {}

    record ExerciseState(long id, boolean quizEnded) {}

    record Submitted(long id, Boolean submitted, List<Reference> submittedAnswers, List<Grade> results) {}

    record Grade(long id, boolean rated, Double score) {}

    /** Use the same one-based student numbers and approximately 70% correct choices on every run. */
    static Attempt answer(Quiz quiz, long submissionId, int student) {
        List<Answer> answers = new ArrayList<>();
        int points = 0;
        for (int i = 0; i < quiz.quizQuestions().size(); i++) {
            var question = quiz.quizQuestions().get(i);
            boolean correct = (student * 47 + i * 31 + (student % 13) * i * 17 + i * i * 3) % 100 < 70;
            var selected = question
                .answerOptions()
                .stream()
                .filter(option -> option.isCorrect() == correct)
                .findFirst()
                .orElseThrow();
            answers.add(new Answer("multiple-choice", new Reference(question.id()), List.of(new Reference(selected.id()))));
            if (correct) {
                points++;
            }
        }
        return new Attempt(new Submission(submissionId, answers), points);
    }
}
