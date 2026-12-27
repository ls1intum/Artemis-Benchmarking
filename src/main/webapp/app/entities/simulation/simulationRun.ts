import { SimulationStats } from './simulationStats';
import { Simulation } from './simulation';
import { LogMessage } from './logMessage';
import { CiStatus } from './ciStatus';

export class SimulationRun {
  constructor(
    public id: number,
    public startDateTime: Date,
    public stats: SimulationStats[],
    public status: Status,
    public simulation: Simulation,
    public logMessages: LogMessage[],
    public endDateTime?: Date,
    public ciStatus?: CiStatus,
    public liveQuizResult?: LiveQuizResult,
  ) {}

  public static of(simulationRun: SimulationRun): SimulationRun {
    return new SimulationRun(
      simulationRun.id,
      simulationRun.startDateTime,
      simulationRun.stats,
      simulationRun.status,
      simulationRun.simulation,
      simulationRun.logMessages,
      simulationRun.endDateTime,
      simulationRun.ciStatus,
      simulationRun.liveQuizResult,
    );
  }
}

export interface QuizLatency {
  first: number;
  p50: number;
  p95: number;
  p99: number;
  last: number;
}

export interface LiveQuizResult {
  courseId: number;
  quizId: number;
  expected: number;
  joined: number;
  started: number;
  submitted: number;
  restoredBeforeStart: number;
  connectedAtDeadline: number;
  received: number;
  valid: number;
  duplicates: number;
  incorrect: number;
  disconnected: number;
  withinTenSeconds: number;
  graceMs: number;
  clockRoundTripMs: number;
  fromCountdown: QuizLatency | null;
  fromDueDate: QuizLatency | null;
  profile?: QuizProfile | null;
}

export enum Status {
  QUEUED = 'QUEUED',
  RUNNING = 'RUNNING',
  FINISHED = 'FINISHED',
  FAILED = 'FAILED',
  CANCELLED = 'CANCELLED',
}

export interface QuizProfile {
  phases: QuizPhase[];
  nodes?: Record<string, ResourceSample[]>;
  notice?: string;
}

export interface QuizPhase {
  name: string;
  startMs: number;
  endMs: number;
  requests?: QuizLatency | null;
}

export interface ResourceSample {
  timeMs: number;
  cpuPercent?: number;
  memoryBytes?: number;
  heapBytes?: number;
  heapMaxBytes?: number;
  gcCount?: number;
  gcPauseMs?: number;
  active?: number;
  maxConnections?: number;
  pending?: number;
}
