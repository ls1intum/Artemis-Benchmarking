import { Component, computed, input, linkedSignal } from '@angular/core';
import { DatePipe, DecimalPipe } from '@angular/common';
import { QuizProfile, ResourceSample } from '../../entities/simulation/simulationRun';

function summarize(samples: ResourceSample[], key: keyof ResourceSample, sum = false): number | undefined {
  const values = samples.map(s => s[key]).filter(value => value != null);
  if (!values.length) {
    return undefined;
  }
  return sum ? values.reduce((total, value) => total + value, 0) : Math.max(...values);
}

@Component({
  selector: 'quiz-profile',
  templateUrl: './quiz-profile.component.html',
  imports: [DatePipe, DecimalPipe],
})
export class QuizProfileComponent {
  readonly profile = input.required<QuizProfile>();
  readonly nodes = computed(() => Object.keys(this.profile().nodes ?? {}).sort());
  readonly node = linkedSignal(() => this.nodes()[0]);
  readonly samples = computed(() => this.profile().nodes?.[this.node()] ?? []);
  readonly host = computed(() => this.samples().some(sample => sample.cpuPercent != null || sample.memoryBytes != null));
  readonly jvm = computed(() => this.samples().some(sample => sample.heapBytes != null || sample.active != null || sample.gcCount != null));
  readonly rows = computed(() =>
    this.profile().phases.map(phase => {
      const samples = this.samples().filter(sample => sample.timeMs >= phase.startMs && sample.timeMs < phase.endMs);
      return {
        phase,
        samples,
        cpu: summarize(samples, 'cpuPercent'),
        memory: summarize(samples, 'memoryBytes'),
        heap: summarize(samples, 'heapBytes'),
        heapMax: summarize(samples, 'heapMaxBytes'),
        gc: summarize(samples, 'gcPauseMs', true),
        pauses: summarize(samples, 'gcCount', true),
        active: summarize(samples, 'active'),
        capacity: summarize(samples, 'maxConnections'),
        pending: summarize(samples, 'pending'),
      };
    }),
  );

  mib(bytes?: number): string {
    return bytes == null ? '—' : Math.round(bytes / 1048576).toLocaleString('en-US');
  }
}
