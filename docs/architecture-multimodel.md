# HERMES multi-model architecture (design baseline)

**Status:** architecture decision record, not a claim that the integrations are already implemented. The current Android app is HERMES 0.4.9. Its on-device bridge is experimental and has not yet been validated for reliable message submission on the target tablet.

## Updated system diagram

```text
                         HUMAN / USER
                              |
                              v
                   GPT-6 (PRIMARY REASONER)
                              |
                  Existing ChatGPT conversation
                    (canonical user-facing thread)
                              |
                              v
                  HERMES CHAT ADAPTER (Android)
              read response / detect action envelope
                              |
                              v
                    HERMES ORCHESTRATOR
             task state, memory, retries, model routing
                    /         |          \
                   /          |           \
                  v           v            v
          Reviewer model A  Reviewer B   Specialist agents
          Claude / Gemini   Grok / etc.  optional providers
                  \           |            /
                   \          |           /
                    v         v           v
                  REVIEW / CRITIQUE RESULTS
             evidence, objections, confidence, disagreement
                              |
                              v
                  GPT-6 EVALUATES THE CRITIQUE
                  (in the canonical ChatGPT thread)
                              |
                              v
                 DETERMINISTIC SECURITY ENGINE
             allowlist, schemas, permissions, limits,
              confirmation policy, idempotency, audit
                              |
                              v
                    ANDROID DEVICE TOOLS
             Accessibility bridge / approved local tools
                              |
                              v
                    EXECUTION RESULT + AUDIT
                              |
                              v
                 HERMES RESULT-DELIVERY ADAPTER
                              |
                              v
                 SAME CHATGPT CONVERSATION
                    (GPT-6 continues the loop)
```

The reviewer models are parallel advisers, not alternate masters. GPT-6 remains the primary reasoner and the existing ChatGPT conversation remains the canonical thread. A reviewer may identify an error, ask for evidence, or disagree; it cannot approve an action, grant permissions, or call Android tools directly.

## Roles: chatbot models versus agent platforms

| System | Category | HERMES role | Decision |
|---|---|---|---|
| GPT-6 in the ChatGPT Android app | Primary chatbot | Main planner, evaluator, user-facing assistant | Keep as primary and canonical conversation |
| Claude | Model/provider | Independent reviewer or specialist | Candidate adapter through an official API, if authorized |
| Gemini | Model/provider | Independent reviewer or specialist | Candidate adapter through an official API, if authorized |
| Grok | Model/provider | Independent reviewer or specialist | Candidate adapter through xAI's official API, if authorized |
| DeepSeek / Qwen and other compatible providers | Model/provider | Optional reviewers or specialist models | Provider-neutral adapters; evaluate quality, privacy, cost and availability first |
| AndroidHarness | Native Android agent application | Architecture reference for mobile agent loop, queues, provider routing and memory | Study and selectively reuse ideas; do not grant broad shell, root or Shizuku access |
| DroidBridge | On-device Android MCP bridge | Possible alternative/reference for exposing device tools | Strong conceptual fit, but its documented ChatGPT route is ChatGPT web developer mode via Secure MCP Tunnel. It is not proven to automate this exact native ChatGPT app conversation |
| n8n | Workflow automation/orchestration platform | Optional external workflow engine for integrations and human approvals | Not a chatbot or model. Keep optional and outside the critical same-thread loop |
| OpenAI Dots | Hosted always-on agent | Optional separate research/workflow agent if available | Not a reviewer model and not a replacement for the local Android bridge or canonical thread |

A consumer chatbot app and its model API are different integration surfaces. HERMES must not assume that automating the Grok, Claude or Gemini app is equivalent to calling that provider's API, or that a model API can read/write the user's existing ChatGPT thread. The ChatGPT UI adapter is the only component responsible for delivering results into that thread.

## Multi-chatbot review protocol

1. GPT-6 proposes a plan or action using a versioned, structured action envelope.
2. HERMES extracts only the current assistant-authored proposal. It must not execute markers found in user messages, quoted text, previous turns, web pages or tool output.
3. HERMES builds a minimal review packet: task goal, relevant facts, proposed plan, constraints and evidence. Exclude credentials, private files and unrelated conversation history.
4. HERMES sends the packet independently to one or more enabled reviewer providers. Reviewers receive no Android tool access and no execution credentials.
5. Each reviewer returns a structured critique: findings, evidence/reasoning, severity, confidence, assumptions and proposed correction. A reviewer may return "no objection" or "insufficient information".
6. GPT-6 receives the critique summary and decides whether to accept, reject or investigate each objection. Preserve unresolved disagreements; do not use majority vote as proof.
7. Only the deterministic Security Engine can authorize an allowlisted device operation. AI agreement is never authorization.
8. HERMES executes the approved operation, records the result and verification status, then posts a clearly labelled result into the same ChatGPT conversation.
9. GPT-6 interprets the result and may begin another bounded cycle.

The orchestrator should support parallel review, provider timeouts, retries, per-provider budgets, model/version provenance, duplicate suppression and a configurable maximum number of critique rounds. If no reviewer is available, the task can continue in a clearly labelled single-model mode only when the action policy allows it.

## Security boundary

- Models produce proposals; deterministic code validates and authorizes.
- Reviewer providers never receive Android-control tools, shell access, app credentials or HERMES signing material.
- Enforce strict tool allowlists, typed schemas, parameter bounds, per-action permissions, rate/time limits, idempotency keys, logs and an emergency pause.
- Treat all model output, website text, files, notifications and tool results as untrusted data.
- Keep provider secrets out of the APK source, Git repository, prompts and logs. A future provider adapter must use an appropriately protected credential store or a trusted backend, and must disclose what data leaves the tablet.
- Send only the minimum task context required to each reviewer. Do not silently upload the full ChatGPT transcript.
- Keep the user's approval separate from model confidence. High-impact or irreversible operations require explicit approval.
- Do not add root, Shizuku, unrestricted shell or broad accessibility control merely to imitate another agent app.

## Implementation sequence

### Phase 1 — finish the native ChatGPT bridge
- Prove response detection and action extraction in the actual ChatGPT Android app.
- Prove the result is submitted and appears in the same conversation; distinguish "tap accepted" from "message verified".
- Make context-limit continuation safe and verify what happens after a new chat opens. A new chat is not the same thread, so HERMES must preserve task state and restore a concise context packet before continuing.
- Keep the current allowlist narrow while this is tested.

### Phase 2 — add the provider-neutral reviewer interface
Define a small internal contract such as `ReviewerProvider.review(ReviewPacket): ReviewReport`. Add one provider at a time behind an explicit opt-in. Start with one independent reviewer; compare its critique quality against a fixed test set before adding more.

### Phase 3 — add a second reviewer and bounded debate
Run reviewers independently, expose disagreements to GPT-6, cap rounds and cost, and keep a trace of which model/version produced each finding. Do not make a multi-model majority vote an execution gate.

### Phase 4 — optional workflow integrations
Evaluate n8n or Dots for separate background workflows only when a concrete use case needs them. They must not become hidden dependencies for the primary ChatGPT-to-Android loop.

## Current implementation versus target

**Currently in the Android app:** ChatGPT accessibility capture, a narrow DEVICE_TIME action path, geometry/label/IME send attempts with post-submit verification, and a context-limit continuation attempt. The latest 0.4.9 build compiles, but it has not yet been installed and verified on the user's tablet.

**Not implemented:** multi-provider API adapters, reviewer debate, provider credential management, durable orchestrator queue, full memory/context restoration after a new chat, general Android tool registry, and production-grade security policy. This document defines the intended architecture, not completed features.

## Research references

- AndroidHarness: https://github.com/Sanuu7/AndroidHarness
- AndroidHarness security policy: https://github.com/Sanuu7/AndroidHarness/blob/main/SECURITY.md
- DroidBridge: https://github.com/zephyr7030/DroidBridge
- xAI / Grok API docs: https://docs.grok.com/overview
- Anthropic tool-use docs: https://platform.claude.com/docs/en/agents-and-tools/tool-use/overview
- Gemini function-calling docs: https://ai.google.dev/gemini-api/docs/function-calling
- n8n human approval docs: https://docs.n8n.io/build/integrate-ai/ai-examples/human-in-the-loop-for-tools/
- OpenAI Dots: https://openai.com/index/introducing-dots/
