import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { QuizProfile } from '../../entities/simulation/simulationRun';
import { QuizProfileComponent } from './quiz-profile.component';

function render(profile: QuizProfile): ComponentFixture<QuizProfileComponent> {
  const fixture = TestBed.createComponent(QuizProfileComponent);
  fixture.componentRef.setInput('profile', profile);
  fixture.detectChanges();
  return fixture;
}

const phases = [
  { name: 'Login', startMs: 1000, endMs: 3000 },
  { name: 'Join', startMs: 3000, endMs: 4000 },
];

describe('QuizProfileComponent', () => {
  it('uses the selected node, attributes each scrape once and keeps real zeroes', () => {
    const fixture = render({
      phases,
      nodes: {
        alpha: [
          { timeMs: 1000, cpuPercent: 50, gcCount: 2, gcPauseMs: 13, active: 3, maxConnections: 10 },
          { timeMs: 2000, cpuPercent: 30, gcCount: 1, gcPauseMs: 4, active: 4, maxConnections: 10 },
          { timeMs: 3000, cpuPercent: 0, pending: 0 },
        ],
        beta: [{ timeMs: 3000, cpuPercent: 95 }],
      },
    });
    const component = fixture.componentInstance;
    expect(component.rows()[0]).toMatchObject({ cpu: 50, pauses: 3, gc: 17, active: 4, capacity: 10 });
    expect(component.rows()[1]).toMatchObject({ cpu: 0, pending: 0 });
    expect(fixture.nativeElement.textContent).toContain('0.0%');
    const select: HTMLSelectElement = fixture.nativeElement.querySelector('select');
    select.value = 'beta';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    expect(component.rows()[0].cpu).toBeUndefined();
    expect(component.rows()[1].cpu).toBe(95);
    expect(fixture.nativeElement.textContent).toContain('95.0%');
  });

  it('keeps phase durations visible without resource monitoring', () => {
    const fixture = render({ phases, nodes: {}, notice: 'Monitoring unavailable' });
    expect(fixture.nativeElement.textContent).toContain('Monitoring unavailable');
    expect(fixture.nativeElement.textContent).toContain('Login');
    expect(fixture.nativeElement.textContent).toContain('2.000');
    expect(fixture.nativeElement.querySelector('select')).toBeNull();
    expect(fixture.nativeElement.querySelector('details')).toBeNull();
  });
});
