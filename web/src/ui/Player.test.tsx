import { act, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { RangeControl } from './Player';

afterEach(() => {
  vi.useRealTimers();
});

describe('position slider', () => {
  it('sends a move although the song plays on', () => {
    vi.useFakeTimers();
    const onCommit = vi.fn();
    const slider = (value: number) => <RangeControl label="Position" value={value} max={200_000} display="" onCommit={onCommit} />;
    const { rerender } = render(slider(1_000));
    fireEvent.change(screen.getByRole('slider', { name: 'Position' }), { target: { value: '60000' } });
    rerender(slider(1_500));
    act(() => {
      vi.advanceTimersByTime(300);
    });
    expect(onCommit).toHaveBeenCalledExactlyOnceWith(60_000);
  });
});
