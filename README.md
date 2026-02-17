## Day 8: Persistent LLM Agent With Token Accounting

Goal: implement an agent that:
- accepts a user prompt
- sends the full dialog history to an LLM over HTTP
- stores dialog history on disk
- restores history after restart
- continues the conversation as if it was never stopped

The agent is implemented as a separate entity: `OpenAIAgent`.
The CLI in `App.kt` is only responsible for reading input and printing output.

### What was added

- token estimation for the current user request before the API call
- token estimation for the whole dialog history sent to the model
- response token accounting from the OpenAI API `usage`
- cumulative token totals across the whole conversation
- optional cost estimation if you provide per-1K-token prices
- local context overflow detection before the request is sent
- `/demo-tokens` mode that compares:
  - a short dialog
  - a long dialog
  - a dialog that exceeds the model context limit

### Run

1. Export API key:
   ```bash
   export OPENAI_API_KEY="your_api_key"
   ```

2. Optionally set the model:
   ```bash
   export OPENAI_MODEL="gpt-4.1-mini"
   ```

3. Optionally set a custom API base URL:
   ```bash
   export OPENAI_BASE_URL="https://api.openai.com/v1"
   ```

4. Optionally set a custom file for persisted history:
   ```bash
   export AGENT_HISTORY_FILE="build/agent-history/messages.json"
   ```

5. Optionally configure token limits and cost:
   ```bash
   export OPENAI_MAX_OUTPUT_TOKENS="600"
   export OPENAI_MODEL_CONTEXT_LIMIT="128000"
   export OPENAI_INPUT_COST_PER_1K_TOKENS="0.0004"
   export OPENAI_OUTPUT_COST_PER_1K_TOKENS="0.0016"
   ```

6. Start the application:
   ```bash
   ./gradlew :app:run
   ```

7. Enter a prompt in the CLI, stop the app, then run it again.
   The agent restores previous `messages` from JSON and continues the same dialog.

Type `exit` to stop.

Type `/demo-tokens` to print a built-in comparison of dialog growth and overflow.

### Output

The app prints:
- the model answer
- token usage from the API response
- token estimate for the current request
- token estimate for the full history sent to the model
- projected context size with `max_output_tokens`
- cumulative token totals for the whole dialog
- optional per-turn and cumulative cost if pricing env vars are set
- a local overflow error if the projected request is bigger than the configured model limit
- the history file path
- the number of restored messages on startup

### Structure

- `app/src/main/kotlin/OpenAIAgent.kt` - sends the whole dialog history to the OpenAI Responses API
- `app/src/main/kotlin/ConversationStore.kt` - saves and loads `messages` in JSON
- `app/src/main/kotlin/ConversationSession.kt` - appends turns, estimates tokens, and blocks overflow locally
- `app/src/main/kotlin/TokenAccounting.kt` - token estimator, cumulative usage totals, and optional cost model
- `app/src/main/kotlin/TokenDemo.kt` - CLI comparison of short, long, and overflowing dialogs
- `app/src/main/kotlin/App.kt` - CLI interface
