import { expect, it } from 'vitest';
import { followViewport } from './viewport';

it('tells the styles how much the keyboard leaves free', () => {
  const view = Object.assign(new EventTarget(), { height: 780.4, offsetTop: 0, scale: 1 });
  const root = document.createElement('html');
  const stop = followViewport({ visualViewport: view, document: { documentElement: root } } as unknown as Window);
  const height = () => root.style.getPropertyValue('--view-height');
  expect(height()).toBe('780px');
  expect(root).not.toHaveAttribute('data-short');

  Object.assign(view, { height: 410, offsetTop: 120 });
  view.dispatchEvent(new Event('resize'));
  expect(height()).toBe('410px');
  expect(root.style.getPropertyValue('--view-top')).toBe('120px');
  expect(root).toHaveAttribute('data-short');

  // Somebody zooms in to read. The page keeps its size.
  Object.assign(view, { height: 200, scale: 2 });
  view.dispatchEvent(new Event('resize'));
  expect(height()).toBe('410px');

  stop();
  Object.assign(view, { height: 780, scale: 1 });
  view.dispatchEvent(new Event('resize'));
  expect(height()).toBe('410px');
});
