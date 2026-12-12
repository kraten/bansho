import { describe, expect, test } from "vitest";
import { MAX_IMAGE_BYTES, fetchVideoPreview } from "../src/ink/previews";
import { webCardSize } from "../src/ink/webCards";

const JPEG = Uint8Array.of(0xff, 0xd8, 0xff, 0xe0, 1, 2, 3);

function answers(routes: Record<string, () => Response>) {
  const asked: string[] = [];
  const fetchImpl = async (input: string): Promise<Response> => {
    asked.push(input);
    for (const [start, answer] of Object.entries(routes)) if (input.startsWith(start)) return answer();
    return new Response("", { status: 404 });
  };
  return { asked, fetchImpl };
}

describe("a YouTube video's preview", () => {
  test("is its oEmbed title and channel and its hqdefault picture, as Android fetches them", async () => {
    const { asked, fetchImpl } = answers({
      "https://www.youtube.com/oembed": () => Response.json({ title: " Me at the zoo ", author_name: "jawed" }),
      "https://i.ytimg.com/vi/": () => new Response(JPEG),
    });
    const preview = await fetchVideoPreview("jNQXAC9IVRw", fetchImpl);
    expect(preview.title).toBe("Me at the zoo");
    expect(preview.channel).toBe("jawed");
    expect(Array.from(preview.picture!)).toEqual(Array.from(JPEG));
    expect(asked).toEqual([
      "https://www.youtube.com/oembed?format=json&url=https%3A%2F%2Fwww.youtube.com%2Fwatch%3Fv%3DjNQXAC9IVRw",
      "https://i.ytimg.com/vi/jNQXAC9IVRw/hqdefault.jpg",
    ]);
  });

  test("still comes when YouTube says nothing, or the network fails", async () => {
    const { fetchImpl } = answers({});
    expect(await fetchVideoPreview("abc", fetchImpl)).toEqual({ title: "", channel: "", picture: null });
    const failing = async (): Promise<Response> => {
      throw new TypeError("offline");
    };
    expect(await fetchVideoPreview("abc", failing)).toEqual({ title: "", channel: "", picture: null });
  });

  test("refuses a picture that is not a JPEG or is too large", async () => {
    const notJpeg = answers({ "https://i.ytimg.com/": () => new Response("<html>") });
    expect((await fetchVideoPreview("abc", notJpeg.fetchImpl)).picture).toBeNull();
    const huge = answers({
      "https://i.ytimg.com/": () => new Response(JPEG, { headers: { "content-length": String(MAX_IMAGE_BYTES + 1) } }),
    });
    expect((await fetchVideoPreview("abc", huge.fetchImpl)).picture).toBeNull();
  });

  test("a video card starts at Android's size", () => {
    expect(webCardSize("video", "Me at the zoo")).toEqual({ width: 320, height: 228 });
  });
});
