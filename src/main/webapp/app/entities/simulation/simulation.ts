import { ArtemisServer } from '../../core/util/artemisServer';
import { SimulationRun } from './simulationRun';

export class Simulation {
  constructor(
    public id: number | undefined,
    public name: string,
    public courseId: number,
    public examId: number,
    public numberOfUsers: number,
    public server: ArtemisServer,
    public mode: Mode,
    public runs: SimulationRun[],
    public creationDate: Date,
    public customizeUserRange: boolean,
    public numberOfCommitsAndPushesFrom: number,
    public numberOfCommitsAndPushesTo: number,
    public onlineIdePercentage: number,
    public passwordPercentage: number,
    public tokenPercentage: number,
    public sshPercentage: number,
    public cancelBuildJobsAfterRun = false,
    public userRange?: string,
    public instructorUsername?: string,
    public instructorPassword?: string,
    /**
     * Share of students who arrive with an empty browser cache and download the whole client bundle.
     * Undefined leaves the decision to the server's configured default.
     */
    public coldCachePercentage?: number,
    public quizQuestionCount?: number,
    public quizDurationSeconds?: number,
  ) {}
}

export function instructorCredentialsProvided(simulation: Simulation): boolean {
  if (simulation.mode === Mode.CREATE_COURSE_AND_EXAM || simulation.mode === Mode.LIVE_QUIZ) {
    // For this mode we need admin credentials, not instructor credentials
    return false;
  }
  return simulation.instructorUsername !== undefined && simulation.instructorPassword !== undefined;
}

export enum Mode {
  LIVE_QUIZ = 'LIVE_QUIZ',
  CREATE_COURSE_AND_EXAM = 'CREATE_COURSE_AND_EXAM',
  EXISTING_COURSE_UNPREPARED_EXAM = 'EXISTING_COURSE_UNPREPARED_EXAM',
  EXISTING_COURSE_PREPARED_EXAM = 'EXISTING_COURSE_PREPARED_EXAM',
  EXISTING_COURSE_CREATE_EXAM = 'EXISTING_COURSE_CREATE_EXAM',
}

export function getTextRepresentation(mode: Mode): string {
  switch (mode) {
    case Mode.LIVE_QUIZ:
      return 'Live quiz';
    case Mode.CREATE_COURSE_AND_EXAM:
      return 'Create course and exam';
    case Mode.EXISTING_COURSE_UNPREPARED_EXAM:
      return 'Existing course, unprepared exam';
    case Mode.EXISTING_COURSE_PREPARED_EXAM:
      return 'Existing course, prepared exam';
    case Mode.EXISTING_COURSE_CREATE_EXAM:
      return 'Existing course, create exam';
  }
}
