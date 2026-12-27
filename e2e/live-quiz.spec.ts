import { expect, test } from '@playwright/test';
import { login } from './helpers';

test('a live quiz can be configured independently of exam settings and reopened', async ({ page }) => {
  await login(page);
  await page.goto('/simulations');
  await page.getByRole('button', { name: 'Create simulation', exact: true }).click();

  const name = 'Quiz settings ' + Date.now();
  await page.getByLabel('Name / Description').fill(name);
  const mode = page.getByLabel('Simulation Mode');
  const save = page.getByRole('button', { name: 'Create Simulation', exact: true });
  await expect(page.getByLabel('Online percentage')).toBeVisible();
  await mode.selectOption('LIVE_QUIZ');
  await expect(page.getByLabel('Online percentage')).toHaveCount(0);
  await expect(page.getByLabel('SSH percentage')).toHaveCount(0);
  await expect(page.getByLabel('Cancel build jobs after the run')).toHaveCount(0);

  const questions = page.getByLabel('Questions (1–10)');
  const duration = page.getByLabel('Duration in seconds');
  await expect(questions).toHaveValue('5');
  await expect(duration).toHaveValue('55');
  await duration.fill('29');
  await expect(save).toBeDisabled();
  await duration.fill('40');
  await questions.fill('11');
  await expect(save).toBeDisabled();
  await questions.fill('7');
  await expect(save).toBeEnabled();

  // Save settings only. The CI stack has no target Artemis instance or benchmark accounts.
  await save.click();
  const card = page.locator('simulation-card').filter({ hasText: name });
  await expect(card).toContainText('7 questions · 40 s');
  await page.reload();
  await card.getByText(name, { exact: true }).click();
  await expect(page.getByRole('row', { name: 'Questions 7' })).toBeVisible();
  await expect(page.getByRole('row', { name: 'Countdown 40 s' })).toBeVisible();
  await card.getByRole('button', { name: 'Delete simulation', exact: true }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Delete' }).click();
  await expect(card).toHaveCount(0);
});
