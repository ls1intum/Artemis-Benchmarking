import { ChangeDetectorRef, Component, OnInit, inject, output } from '@angular/core';
import { getTextRepresentation, Mode, Simulation } from '../../entities/simulation/simulation';
import { ArtemisServer } from '../../core/util/artemisServer';
import { ProfileService } from '../profiles/profile.service';
import { SimulationsService } from '../../simulations/simulations.service';
import { faEye, faEyeSlash } from '@fortawesome/free-solid-svg-icons';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ModeExplanationComponent } from '../mode-explanation/mode-explanation.component';

@Component({
  selector: 'create-simulation-box',
  templateUrl: './create-simulation-box.component.html',
  styleUrls: ['./create-simulation-box.component.scss'],
  imports: [FormsModule, RouterLink, FaIconComponent, ModeExplanationComponent],
})
export class CreateSimulationBoxComponent implements OnInit {
  faEye = faEye;
  faEyeSlash = faEyeSlash;

  readonly simulationToCreate = output<Simulation>();

  name = 'new-simulation-01';
  numberOfUsers = 10;
  courseId = 0;
  examId = 0;
  quizQuestionCount = 5;
  quizDurationSeconds = 55;
  server = ArtemisServer.TS1;
  mode = Mode.CREATE_COURSE_AND_EXAM;
  customizeUserRange = false;
  userRange = '';
  numberOfCommitsAndPushesFrom = 8;
  numberOfCommitsAndPushesTo = 15;
  // On by default, because the default mode creates its own course and a run of a few hundred students queues
  // thousands of builds that keep the agents busy long after the measurement is over, distorting the next run in a
  // series. Only offered for CREATE_COURSE_AND_EXAM: cancelling covers a whole course, so against an existing course
  // it would reach build jobs belonging to real students. See modeAllowsCancellingBuildJobs below.
  cancelBuildJobsAfterRun = true;
  instructorUsername = '';
  instructorPassword = '';
  passwordPercentage = 100;
  tokenPercentage = 0;
  sshPercentage = 0;
  onlineIdePercentage = 0;
  /**
   * Share of students who arrive with an empty browser cache and download the whole client bundle.
   *
   * Left empty the server decides, which is what every simulation did before this was settable. A real exam is
   * nowhere near fully cold - Angular's content-hashed filenames survive across sessions, so a student who has used
   * Artemis since the last deployment requests only index.html - and at 100 the bundle phase dominates the run.
   */
  coldCachePercentage: number | null = null;

  /**
   * Whether cancelling this run's build jobs is offered at all.
   *
   * Cancellation is scoped to a course rather than to the run, so it is only safe when the run created the course and
   * therefore owns every build job in it. The server refuses it for the other modes regardless of what is sent.
   */
  get modeAllowsCancellingBuildJobs(): boolean {
    return this.mode === Mode.CREATE_COURSE_AND_EXAM;
  }

  availableServers = Object.values(ArtemisServer);
  availableModes = [
    Mode.CREATE_COURSE_AND_EXAM,
    Mode.LIVE_QUIZ,
    Mode.EXISTING_COURSE_CREATE_EXAM,
    Mode.EXISTING_COURSE_PREPARED_EXAM,
    Mode.EXISTING_COURSE_UNPREPARED_EXAM,
  ];
  serversWithCleanupEnabled: ArtemisServer[] = [];
  showPassword = false;

  protected readonly Mode = Mode;
  protected readonly ArtemisServer = ArtemisServer;
  protected readonly getTextRepresentation = getTextRepresentation;

  private profileService = inject(ProfileService);
  private simulationService = inject(SimulationsService);
  private cdr = inject(ChangeDetectorRef);

  ngOnInit(): void {
    this.profileService.getProfileInfo().subscribe(profileInfo => {
      if (profileInfo.inProduction && this.availableServers.includes(ArtemisServer.LOCAL)) {
        const index = this.availableServers.indexOf(ArtemisServer.LOCAL);
        this.availableServers.splice(index, 1);
      } else if (!profileInfo.inProduction && !this.availableServers.includes(ArtemisServer.LOCAL)) {
        this.availableServers.push(ArtemisServer.LOCAL);
      }
    });
    this.simulationService.getServersWithCleanupEnabled().subscribe(servers => {
      this.serversWithCleanupEnabled = servers;
    });
  }

  onAnyInput(): void {
    this.cdr.detectChanges(); // add this
  }

  createSimulation(): void {
    if (this.inputValid()) {
      const quiz = this.mode === Mode.LIVE_QUIZ;
      const simulation: Simulation = new Simulation(
        undefined,
        this.name,
        quiz ? 0 : this.courseId,
        quiz ? 0 : this.examId,
        this.numberOfUsers,
        this.server,
        this.mode,
        [],
        new Date(),
        this.customizeUserRange,
        quiz ? 0 : this.numberOfCommitsAndPushesFrom,
        quiz ? 0 : this.numberOfCommitsAndPushesTo,
        quiz ? 0 : this.onlineIdePercentage,
        quiz ? 0 : this.passwordPercentage,
        quiz ? 0 : this.tokenPercentage,
        quiz ? 0 : this.sshPercentage,
        this.modeAllowsCancellingBuildJobs && this.cancelBuildJobsAfterRun,
        this.userRange,
        !quiz && this.instructorUsername.length > 0 ? this.instructorUsername : undefined,
        !quiz && this.instructorPassword.length > 0 ? this.instructorPassword : undefined,
        quiz ? undefined : (this.coldCachePercentage ?? undefined),
        quiz ? this.quizQuestionCount : undefined,
        quiz ? this.quizDurationSeconds : undefined,
      );
      this.simulationToCreate.emit(simulation);
      this.instructorUsername = '';
      this.instructorPassword = '';
      this.showPassword = false;
    }
  }

  inputValid(): boolean {
    const validCohort =
      this.name.length > 0 &&
      ((!this.customizeUserRange && this.numberOfUsers > 0) || (this.customizeUserRange && this.userRange.length > 0));
    if (this.mode === Mode.LIVE_QUIZ) {
      return (
        validCohort &&
        Number.isInteger(this.quizQuestionCount) &&
        this.quizQuestionCount >= 1 &&
        this.quizQuestionCount <= 10 &&
        Number.isInteger(this.quizDurationSeconds) &&
        this.quizDurationSeconds >= 30 &&
        this.quizDurationSeconds <= 600
      );
    }
    const basicRequirements =
      validCohort &&
      this.numberOfCommitsAndPushesFrom > 0 &&
      this.numberOfCommitsAndPushesTo > this.numberOfCommitsAndPushesFrom &&
      this.sshPercentage + this.tokenPercentage + this.passwordPercentage + this.onlineIdePercentage === 100 &&
      // Empty is valid and means "let the server decide"; a value outside 0-100 is not a share of anything.
      (this.coldCachePercentage === null || (this.coldCachePercentage >= 0 && this.coldCachePercentage <= 100));

    if (this.mode === Mode.CREATE_COURSE_AND_EXAM) {
      return basicRequirements;
    }
    if (this.mode === Mode.EXISTING_COURSE_CREATE_EXAM) {
      return basicRequirements && this.courseId > 0;
    }
    return basicRequirements && this.courseId > 0 && this.examId > 0;
  }
}
