import { POSITION_STEPS, PRESSURE_STEPS, quantise } from "../model/strokeCodec";
import { strokePoints, type InputTool, type Sample, type StrokePoints } from "../model/strokePoints";

/** The tool a pointer event came from, in the stroke format's terms. */
export function inputTool(event: PointerEvent): InputTool {
  switch (event.pointerType) {
    case "pen":
      return "stylus";
    case "touch":
      return "touch";
    case "mouse":
      return "mouse";
    default:
      return "unknown";
  }
}

type AngledPointerEvent = PointerEvent & { altitudeAngle?: number; azimuthAngle?: number };

const HALF_PI = Math.PI / 2;
const FULL_TURN = Math.PI * 2;

/**
 * The pen's angles in the stroke format's terms, the same as Android's and the
 * iPhone and iPad app's: tilt is 0 upright and pi/2 flat, and orientation is 0
 * for a pen whose back end points left, growing clockwise. Pointer events give
 * the angle the back end points at (`azimuthAngle`, 0 to the right), or only
 * the two tilts in degrees on older browsers; the spec's conversion is used then.
 */
export function penAngles(event: PointerEvent): { tilt: number; orientation: number } {
  const angled = event as AngledPointerEvent;
  let altitude = angled.altitudeAngle;
  let azimuth = angled.azimuthAngle;
  if (typeof altitude !== "number" || typeof azimuth !== "number") {
    const tiltX = (event.tiltX * Math.PI) / 180;
    const tiltY = (event.tiltY * Math.PI) / 180;
    if (tiltX === 0 && tiltY === 0) {
      altitude = HALF_PI;
      azimuth = 0;
    } else {
      const tanX = Math.tan(tiltX);
      const tanY = Math.tan(tiltY);
      azimuth = Math.atan2(tanY, tanX);
      altitude = Math.atan(1 / Math.hypot(tanX, tanY));
    }
  }
  return {
    tilt: Math.min(Math.max(HALF_PI - altitude, 0), HALF_PI),
    orientation: turn(azimuth + Math.PI),
  };
}

/** An angle in [0, 2 pi). */
function turn(angle: number): number {
  const value = angle % FULL_TURN;
  const positive = value < 0 ? value + FULL_TURN : value;
  return positive < FULL_TURN ? positive : 0;
}

/**
 * Gathers one stroke's samples from pointer events, in page points.
 *
 * Only a stylus keeps pressure, and its angles when the device reports any:
 * a mouse or a finger gives the browser's made-up 0.5, which is not worth
 * storing. Times are whole milliseconds since the first sample and never go
 * back. A sample that would be stored at the same place as the one before it
 * (and with the same pressure) adds nothing, and is left out.
 */
export class StrokeCapture {
  readonly tool: InputTool;
  readonly samples: Sample[] = [];
  private readonly start: number;
  private sawAngles = false;

  constructor(
    first: PointerEvent,
    private readonly toPage: (clientX: number, clientY: number) => { x: number; y: number },
  ) {
    this.tool = inputTool(first);
    this.start = first.timeStamp;
    this.add(first);
  }

  add(event: PointerEvent): void {
    const { x, y } = this.toPage(event.clientX, event.clientY);
    if (!Number.isFinite(x) || !Number.isFinite(y)) return;
    const previous = this.samples[this.samples.length - 1];
    const t = Math.min(Math.max(Math.round(event.timeStamp - this.start), previous?.t ?? 0), 2_147_483_647);
    const sample: Sample = { x, y, t };
    if (this.tool === "stylus") {
      sample.pressure = Math.min(Math.max(event.pressure, 0), 1);
      const { tilt, orientation } = penAngles(event);
      sample.tilt = tilt;
      sample.orientation = orientation;
      if (tilt > 0) this.sawAngles = true;
    }
    if (previous && this.sameAs(previous, sample)) return;
    this.samples.push(sample);
  }

  private sameAs(one: Sample, other: Sample): boolean {
    return (
      quantise(one.x, POSITION_STEPS) === quantise(other.x, POSITION_STEPS) &&
      quantise(one.y, POSITION_STEPS) === quantise(other.y, POSITION_STEPS) &&
      quantise(one.pressure ?? 0, PRESSURE_STEPS) === quantise(other.pressure ?? 0, PRESSURE_STEPS)
    );
  }

  /** The samples so far, ready to be stored. */
  points(): StrokePoints {
    const stylus = this.tool === "stylus";
    return strokePoints(this.samples, this.tool, {
      pressure: stylus,
      tilt: stylus && this.sawAngles,
      orientation: stylus && this.sawAngles,
    });
  }
}
