/*
 * Animated values, as Compose's `Animatable` with `spring` and `tween`
 * specs, so the library moves as Android's does: the same damping and
 * stiffness, the same durations and easing curves. Each value is redrawn
 * through a callback on every frame; nothing here hides content while it
 * moves.
 */

export interface Spring {
  readonly kind: "spring";
  /** 1 is critically damped; lower bounces. */
  readonly damping: number;
  readonly stiffness: number;
  /** How near the target, and how slow, counts as arrived. */
  readonly threshold?: number;
}

export interface Tween {
  readonly kind: "tween";
  readonly duration: number;
  readonly easing: (t: number) => number;
}

export type MotionSpec = Spring | Tween;

export function spring(damping: number, stiffness: number, threshold = 0.01): Spring {
  return { kind: "spring", damping, stiffness, threshold };
}

export function tween(duration: number, easing: (t: number) => number = FAST_OUT_SLOW_IN): Tween {
  return { kind: "tween", duration, easing };
}

/** A CSS-style cubic Bezier easing curve from (0, 0) to (1, 1). */
export function cubicBezier(x1: number, y1: number, x2: number, y2: number): (t: number) => number {
  const at = (a: number, b: number, t: number) => 3 * a * t * (1 - t) ** 2 + 3 * b * t * t * (1 - t) + t ** 3;
  return (x: number) => {
    if (x <= 0) return 0;
    if (x >= 1) return 1;
    let lo = 0;
    let hi = 1;
    let t = x;
    for (let i = 0; i < 24; i++) {
      const guess = at(x1, x2, t);
      if (Math.abs(guess - x) < 1e-5) break;
      if (guess < x) lo = t;
      else hi = t;
      t = (lo + hi) / 2;
    }
    return at(y1, y2, t);
  };
}

export const FAST_OUT_SLOW_IN = cubicBezier(0.4, 0, 0.2, 1);

/** True when the person has asked for less motion. */
export function reducedMotion(): boolean {
  return typeof matchMedia === "function" && matchMedia("(prefers-reduced-motion: reduce)").matches;
}

/** One number that moves toward targets over frames. */
export class Animated {
  value: number;
  private velocity = 0;
  private frame = 0;
  private finish: (() => void) | null = null;

  constructor(
    initial: number,
    private readonly onFrame: (value: number) => void = () => undefined,
  ) {
    this.value = initial;
  }

  get running(): boolean {
    return this.frame !== 0;
  }

  /** Jumps to `value` at once, ending any motion. */
  snapTo(value: number): void {
    this.stop();
    this.value = value;
    this.velocity = 0;
    this.onFrame(value);
  }

  stop(): void {
    if (this.frame !== 0) cancelAnimationFrame(this.frame);
    this.frame = 0;
    const done = this.finish;
    this.finish = null;
    done?.();
  }

  /** Moves to `target`; resolves when it arrives or is interrupted by another move. */
  animateTo(target: number, spec: MotionSpec): Promise<void> {
    this.stop();
    return new Promise((resolve) => {
      this.finish = resolve;
      let last = performance.now();
      const from = this.value;
      const started = last;
      const step = (now: number) => {
        if (spec.kind === "tween") {
          const t = spec.duration <= 0 ? 1 : Math.min(1, (now - started) / spec.duration);
          this.value = from + (target - from) * spec.easing(t);
          this.velocity = 0;
          if (t >= 1) return this.arrive(target);
        } else {
          // Damped spring, as Compose's: unit mass, stepped finely for stability.
          let dt = Math.min(0.05, Math.max(0, (now - last) / 1000));
          const omega = Math.sqrt(spec.stiffness);
          while (dt > 0) {
            const h = Math.min(dt, 1 / 600);
            const force = -spec.stiffness * (this.value - target) - 2 * spec.damping * omega * this.velocity;
            this.velocity += force * h;
            this.value += this.velocity * h;
            dt -= h;
          }
          const threshold = spec.threshold ?? 0.01;
          if (Math.abs(this.value - target) < threshold && Math.abs(this.velocity) < threshold * 10) {
            return this.arrive(target);
          }
        }
        last = now;
        this.onFrame(this.value);
        this.frame = requestAnimationFrame(step);
      };
      this.frame = requestAnimationFrame(step);
    });
  }

  private arrive(target: number): void {
    this.value = target;
    this.velocity = 0;
    this.frame = 0;
    this.onFrame(target);
    const done = this.finish;
    this.finish = null;
    done?.();
  }
}
