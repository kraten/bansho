/** Times and greetings, as the library says them. */

import { S } from "./strings";

/** A greeting for the hour of the day, 0 to 23. */
export function greetingFor(hour: number): string {
  if (hour >= 5 && hour <= 11) return S.greetingMorning;
  if (hour >= 12 && hour <= 16) return S.greetingAfternoon;
  return S.greetingEvening;
}

/**
 * A moment the way a person would say it, as Android's `describeTime`:
 * "Today, 5:57 AM", "Yesterday, 9:02 PM", then the day and month with the
 * time, and in any other year the date alone. The words and their order come
 * from the browser, so they follow the reader's language and clock.
 */
export function describeTime(time: number, now: number, locale?: string): string {
  const day = startOfDay(time);
  const today = startOfDay(now);
  const yesterday = startOfDay(today - 12 * 60 * 60 * 1000);
  const that = new Date(time);
  let date: string;
  if (day === today || day === yesterday) {
    const words = new Intl.RelativeTimeFormat(locale, { numeric: "auto" }).format(day === today ? 0 : -1, "day");
    date = words.charAt(0).toLocaleUpperCase(locale) + words.slice(1);
  } else if (that.getFullYear() === new Date(now).getFullYear()) {
    date = new Intl.DateTimeFormat(locale, { month: "short", day: "numeric" }).format(that);
  } else {
    return new Intl.DateTimeFormat(locale, { month: "short", day: "numeric", year: "numeric" }).format(that);
  }
  const clock = new Intl.DateTimeFormat(locale, { hour: "numeric", minute: "2-digit" }).format(that);
  return S.dayAndTime(date, clock);
}

/** The local midnight that starts the day `time` falls in. */
function startOfDay(time: number): number {
  const at = new Date(time);
  return new Date(at.getFullYear(), at.getMonth(), at.getDate()).getTime();
}
