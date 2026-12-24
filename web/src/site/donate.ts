/*
 * Where a donation is made. The two app stores charge for a place in them,
 * and Bansho earns nothing, so the site asks for help with that.
 *
 * Every part of the site that asks stands between `<!--donate-->` and
 * `<!--/donate-->` in the pages, with `%DONATE%` for the address. While the
 * address here is empty a build leaves all of those parts out, so nobody is
 * sent to a page that does not exist.
 */

/** The page that takes donations. */
export const DONATE_AT = "https://ko-fi.com/kraten";

/** A page of the site with its asking parts leading to `at`, or without them when there is no address. */
export function withDonations(html: string, at: string): string {
  if (at === "") return html.replace(/[ \t]*<!--donate-->[\s\S]*?<!--\/donate-->[ \t]*\n?/g, "");
  if (!/^https:\/\/[a-z0-9.-]+\/[\w./-]*$/i.test(at)) throw new Error(`Not an address for donations: ${at}`);
  return html.replace(/[ \t]*<!--\/?donate-->[ \t]*\n?/g, "").replaceAll("%DONATE%", at);
}
