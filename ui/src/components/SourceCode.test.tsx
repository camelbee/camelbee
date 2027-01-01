import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { SourceCode } from './SourceCode';

const lines = (container: HTMLElement) => [...container.querySelectorAll<HTMLElement>('[data-line]')];

describe('SourceCode', () => {
  it('shows plain code when the agent says nothing more about it', () => {
    const { container } = render(<SourceCode source={{ code: 'a <b>x</b>\nb' }} />);
    expect(container.querySelector('pre')!.textContent).toBe('a <b>x</b>\nb');
    expect(lines(container)).toHaveLength(0);
  });

  it('marks the failing lines, with the numbers of the file', () => {
    const { container } = render(<SourceCode source={{ code: 'a\nb\nc\nd', firstLine: 40, failingFrom: 41, failingTo: 42 }} />);
    expect(lines(container).map((l) => l.dataset.line)).toEqual(['40', '41', '42', '43']);
    expect(lines(container).filter((l) => l.dataset.fails).map((l) => l.textContent)).toEqual(['b\n', 'c\n']);
    expect(screen.getByText(/Lines 41 to 42 fail/)).toBeInTheDocument();
    expect(screen.queryByText(/Suggested change/)).toBeNull();
  });

  it('shows the difference with the suggestion, and asks for it once', () => {
    const onApply = vi.fn();
    const source = { code: 'a\nb', failingFrom: 2, suggestion: 'a\n<i>B</i>\nc' };
    const { container, rerender } = render(<SourceCode source={source} onApply={onApply} />);
    expect(screen.queryByText('Ask to make this change')).toBeNull();

    fireEvent.click(screen.getByText('Suggested change (−1 +2)'));
    expect(lines(container).map((l) => l.textContent)).toEqual(['  a\n', '- b\n', '+ <i>B</i>\n', '+ c\n']);
    fireEvent.click(screen.getByText('Ask to make this change'));
    expect(onApply).toHaveBeenCalledTimes(1);
    expect(screen.getByText('Asked')).toBeDisabled();

    rerender(<SourceCode source={{ ...source, suggestion: 'x' }} onApply={onApply} />);
    fireEvent.click(screen.getByText(/Suggested change/));
    expect(screen.getByText('Ask to make this change')).toBeEnabled();
  });

  it('cannot ask when there is no agent', () => {
    render(<SourceCode source={{ code: 'a', suggestion: 'b' }} />);
    fireEvent.click(screen.getByText(/Suggested change/));
    expect(screen.queryByText('Ask to make this change')).toBeNull();
  });
});
