import { questionFromAskUserInput } from "../../../../src/daemon/agents/claude/question.js";

describe("questionFromAskUserInput", () => {
  it("maps the question, stripping (Recommended) case-insensitively", () => {
    expect(
      questionFromAskUserInput("t1", {
        questions: [
          {
            question: "Pick?",
            multiSelect: true,
            options: [
              { label: "A (recommended)", description: "d" },
              { label: "B" },
              { nolabel: 1 },
            ],
          },
        ],
      }),
    ).toEqual({
      kind: "question",
      id: "t1",
      text: "Pick?",
      multiSelect: true,
      allowsText: true,
      options: [{ label: "A", description: "d", recommended: true }, { label: "B" }],
    });
  });

  it("puts the questions after the first in more, each with its header", () => {
    const pending = questionFromAskUserInput("t2", {
      questions: [
        { header: "Stack", question: "Which stack?", options: [{ label: "React" }] },
        { header: "", question: "Mock link?", multiSelect: true, options: [] },
      ],
    });
    expect(pending).toMatchObject({ header: "Stack", text: "Which stack?" });
    expect(pending?.more).toEqual([
      { text: "Mock link?", multiSelect: true, allowsText: true, options: [] },
    ]);
  });

  it.each([
    undefined,
    null,
    "x",
    {},
    { questions: [] },
    { questions: [{ question: 3 }] },
    { questions: [{ question: "ok" }, { nope: 1 }] },
  ])("returns undefined for malformed input %j", (input) =>
    expect(questionFromAskUserInput("t", input)).toBeUndefined(),
  );
});
