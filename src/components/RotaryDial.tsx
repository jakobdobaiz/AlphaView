import React, { useEffect, useRef, useState } from 'react';
import {
  computeDialStepsFromDelta,
  stepCandidateByOffset,
} from '../core/monitorMath';

interface RotaryDialProps {
  label: string;
  candidates: readonly string[];
  currentValue: string;
  formatValue: (val: string) => string;
  disabled?: boolean;
  onChangeValue: (nextVal: string) => void;
}

const ITEM_SPACING_PX = 68;
const SUB_TICKS_PER_STEP = 4;

/**
 * Full-row horizontal tactile camera jog-wheel (Drehregler).
 * Touch-swiping or dragging left/right anywhere along the row rotates through
 * exposure values under a fixed central dark-sage indicator needle.
 */
export function RotaryDial({
  label,
  candidates,
  currentValue,
  formatValue,
  disabled = false,
  onChangeValue,
}: RotaryDialProps) {
  const draggingRef = useRef(false);
  const startXRef = useRef(0);
  const lastXRef = useRef(0);
  const totalMovedRef = useRef(0);
  const accumPxRef = useRef(0);
  const liveValueRef = useRef(currentValue);
  liveValueRef.current = currentValue;

  const [dragOffsetPx, setDragOffsetPx] = useState(0);
  const [isDragging, setIsDragging] = useState(false);

  const currentIdx = Math.max(0, candidates.indexOf(currentValue));
  const total = Math.max(1, candidates.length);

  // Reset residual drag accumulation cleanly whenever user switches Zeit / Blende / ISO / EV
  useEffect(() => {
    accumPxRef.current = 0;
    setDragOffsetPx(0);
    draggingRef.current = false;
    setIsDragging(false);
  }, [label]);

  const commitSteps = (steps: number) => {
    if (steps === 0 || disabled) return;
    const next = stepCandidateByOffset(candidates, liveValueRef.current, steps);
    if (next !== liveValueRef.current) {
      liveValueRef.current = next;
      if (typeof navigator !== 'undefined' && typeof navigator.vibrate === 'function') {
        navigator.vibrate(6);
      }
      onChangeValue(next);
    }
  };

  const handlePointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    if (disabled) return;
    draggingRef.current = true;
    setIsDragging(true);
    startXRef.current = e.clientX;
    lastXRef.current = e.clientX;
    totalMovedRef.current = 0;
    accumPxRef.current = 0;
    setDragOffsetPx(0);
    e.currentTarget.setPointerCapture(e.pointerId);
    e.currentTarget.focus();
  };

  const handlePointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!draggingRef.current || disabled) return;
    const dx = e.clientX - lastXRef.current;
    lastXRef.current = e.clientX;
    totalMovedRef.current += Math.abs(dx);

    // Swiping left moves the scale left -> increases index (+1); swiping right -> decreases (-1)
    accumPxRef.current -= dx;
    const { steps, remainder } = computeDialStepsFromDelta(
      accumPxRef.current,
      ITEM_SPACING_PX * 0.38,
    );
    if (steps !== 0) {
      accumPxRef.current = remainder;
      commitSteps(steps);
    }
    setDragOffsetPx(-accumPxRef.current * 0.85);
  };

  const handlePointerUp = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!draggingRef.current) return;
    draggingRef.current = false;
    setIsDragging(false);
    setDragOffsetPx(0);

    // Tap (minimal drag) on left/right side of center steps directly to the tapped slot
    if (totalMovedRef.current < 8 && !disabled) {
      const rect = e.currentTarget.getBoundingClientRect();
      const relX = e.clientX - (rect.left + rect.width / 2);
      const slotOffset = Math.round(relX / ITEM_SPACING_PX);
      if (slotOffset !== 0) {
        commitSteps(slotOffset);
      }
    }
    accumPxRef.current = 0;
  };

  const handleWheel = (e: React.WheelEvent<HTMLDivElement>) => {
    if (disabled) return;
    const dir = e.deltaY > 0 || e.deltaX > 0 ? 1 : -1;
    commitSteps(dir);
  };

  const handleKeyDown = (e: React.KeyboardEvent<HTMLDivElement>) => {
    if (disabled) return;
    if (e.key === 'ArrowRight' || e.key === 'ArrowUp') {
      e.preventDefault();
      commitSteps(1);
    } else if (e.key === 'ArrowLeft' || e.key === 'ArrowDown') {
      e.preventDefault();
      commitSteps(-1);
    } else if (e.key === 'Home' && candidates.length > 0) {
      e.preventDefault();
      onChangeValue(candidates[0]);
    } else if (e.key === 'End' && candidates.length > 0) {
      e.preventDefault();
      onChangeValue(candidates[candidates.length - 1]);
    }
  };

  // Render a wide symmetric window around the active index for butter-smooth scrubbing
  const visibleRadius = 9;
  const startSlot = Math.max(0, currentIdx - visibleRadius);
  const endSlot = Math.min(candidates.length - 1, currentIdx + visibleRadius);
  const visibleIndices: number[] = [];
  for (let i = startSlot; i <= endSlot; i++) {
    visibleIndices.push(i);
  }

  return (
    <div
      role="slider"
      tabIndex={disabled ? -1 : 0}
      aria-label={`Drehregler für ${label} (nach links oder rechts wischen)`}
      aria-valuemin={0}
      aria-valuemax={Math.max(0, total - 1)}
      aria-valuenow={currentIdx}
      aria-valuetext={formatValue(currentValue)}
      aria-disabled={disabled}
      data-testid="exposure-rotary-dial"
      data-dial-index={currentIdx}
      onPointerDown={handlePointerDown}
      onPointerMove={handlePointerMove}
      onPointerUp={handlePointerUp}
      onPointerCancel={handlePointerUp}
      onWheel={handleWheel}
      onKeyDown={handleKeyDown}
      className={`relative flex-1 min-w-0 h-[58px] rounded-xl border overflow-hidden select-none touch-none outline-none focus-visible:ring-2 focus-visible:ring-offset-1 ${
        disabled ? 'opacity-45 cursor-not-allowed' : isDragging ? 'cursor-grabbing' : 'cursor-grab'
      }`}
      style={{
        backgroundColor: 'var(--av-surface)',
        borderColor: isDragging ? 'var(--av-accent)' : 'var(--av-border)',
        '--tw-ring-color': 'var(--av-accent)',
      } as React.CSSProperties}
    >
      {/* Subtle tactile edge fade masks */}
      <div
        className="absolute inset-y-0 left-0 w-10 z-20 pointer-events-none"
        style={{
          background: 'linear-gradient(to right, var(--av-surface), transparent)',
        }}
      />
      <div
        className="absolute inset-y-0 right-0 w-10 z-20 pointer-events-none"
        style={{
          background: 'linear-gradient(to left, var(--av-surface), transparent)',
        }}
      />

      {/* Fixed central active highlight frame & dark sage index needle */}
      <div
        className="absolute left-1/2 top-0 bottom-0 -translate-x-1/2 w-[70px] z-10 pointer-events-none border-x"
        style={{
          backgroundColor: 'var(--av-accent-soft)',
          borderColor: 'var(--av-accent)',
          opacity: 0.72,
        }}
      />
      <div
        className="absolute left-1/2 top-0 -translate-x-1/2 w-0.5 h-3 z-30 pointer-events-none rounded-b-full"
        style={{ backgroundColor: 'var(--av-accent)' }}
      />
      <div
        className="absolute left-1/2 bottom-0 -translate-x-1/2 w-0.5 h-2.5 z-30 pointer-events-none rounded-t-full"
        style={{ backgroundColor: 'var(--av-accent)' }}
      />

      {/* Sliding knurled tick ruler + values */}
      <div
        className="absolute inset-0 z-20 pointer-events-none"
        style={{
          transform: `translateX(${dragOffsetPx.toFixed(1)}px)`,
          transition: isDragging ? 'none' : 'transform 140ms cubic-bezier(0.16, 1, 0.3, 1)',
        }}
      >
        {visibleIndices.map((idx) => {
          const offsetFromCenter = (idx - currentIdx) * ITEM_SPACING_PX;
          const isCurrent = idx === currentIdx;
          const distSteps = Math.abs(idx - currentIdx);
          const opacity = isCurrent ? 1 : Math.max(0.28, 0.85 - distSteps * 0.14);

          return (
            <div
              key={candidates[idx]}
              className="absolute top-0 bottom-0 flex flex-col items-center justify-between py-1.5"
              style={{
                left: `calc(50% + ${offsetFromCenter}px)`,
                width: `${ITEM_SPACING_PX}px`,
                transform: 'translateX(-50%)',
                opacity,
              }}
            >
              {/* Top major & intermediate knurled dial ticks */}
              <div className="relative w-full h-2.5 flex items-start justify-center">
                <span
                  className="w-[1.5px] rounded-full"
                  style={{
                    height: isCurrent ? '10px' : '7px',
                    backgroundColor: isCurrent ? 'var(--av-accent)' : 'var(--av-text-muted)',
                  }}
                />
                {idx < candidates.length - 1 &&
                  Array.from({ length: SUB_TICKS_PER_STEP - 1 }).map((_, subIdx) => {
                    const frac = (subIdx + 1) / SUB_TICKS_PER_STEP;
                    return (
                      <span
                        key={subIdx}
                        className="absolute top-0 w-px h-1.5"
                        style={{
                          left: `calc(50% + ${frac * ITEM_SPACING_PX}px)`,
                          backgroundColor: 'var(--av-text-muted)',
                          opacity: 0.4,
                        }}
                      />
                    );
                  })}
              </div>

              {/* Tabular Raleway Value */}
              <span
                data-testid={isCurrent ? 'rotary-dial-value' : undefined}
                className={`font-telemetry leading-none whitespace-nowrap ${
                  isCurrent ? 'text-sm sm:text-base font-bold' : 'text-xs font-medium'
                }`}
                style={{
                  color: isCurrent ? 'var(--av-accent)' : 'var(--av-text)',
                }}
              >
                {formatValue(candidates[idx])}
              </span>

              {/* Bottom subtle ruler line tick */}
              <span
                className="w-px h-1.5"
                style={{
                  backgroundColor: isCurrent ? 'var(--av-accent)' : 'var(--av-border)',
                }}
              />
            </div>
          );
        })}
      </div>
    </div>
  );
}
