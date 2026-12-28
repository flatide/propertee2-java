# Changelog

## 0.63.1

**A copy of a `FILE_LINES` array is a deep copy.** No language change (spec v0.48.0, 198 conformance
fixtures; `66_sort` and `138_file_lines` check more). Found by the review of a change to the Rust port.

- **A copy of a `FILE_LINES` array copies what the script put into it.** Once such an array is read it
  is an ordinary array, but a copy of it was of the array only: after `lines.1 = {"n": 1}`, the
  object in it was shared by every copy, so `other = lines` and then `other.1.n = 2` changed
  `lines.1.n` too. So did a function changing its argument, and a loop variable
  (`loop row in lines`) changed the array. A host function got the script's own object as well, and
  one that changed its argument changed the script's array. After `y.1.all = x` such an array could
  hold itself, and printing it ended the engine with a `StackOverflowError`. All of them are deep
  copies now, as the spec says and as every other array was. Lines, which are texts, were never
  affected, and neither is an array that nothing has read yet. A copy of a read array takes as long
  as a copy of any array of that size. No spec change. (`FileLinesTest`, fixture `138_file_lines`)
- Tests: fixture `66_sort` pins the order of strings, by character code, which spec v0.48.0 now states
  ("Order of Text"). The runtime had it; nothing in it changed.

## 0.63.0

**Spec v0.48.0 — a loop goes over a copy of its collection.** No grammar change (198 conformance
fixtures; `204_loop_goes_over_a_copy` is new).

- **Behavior change: a loop goes over a deep copy taken when it starts.** The copy was of the outer
  array or object only, so a change the body made inside an element still to come (`a.2.x = 9`)
  showed in the loop variable, while an element assigned (`a.3 = 9`) did not. Neither does now. The
  variable is changed at once and keeps the change after the loop; the current element is read with
  the key (`a.$i.x`). An element is not copied again for the loop variable and is let go when
  the loop has passed it, so a whole loop copies as much as before. The copy is made at once,
  though: it takes the memory of an assignment, and a loop that ends early with `break` has copied
  the rest too. A `FILE_LINES` array is still streamed.
- **A thread's value in the result is its own.** Threads that returned the same global
  (`return ::list`) shared one value: after `r.a.value.1 = 99`, `r.b.value` had changed too. The
  value is now copied into the result, as an assignment copies it, and so is what an `onstop` block
  returns. No spec change.
- **Tests:** fixtures `201_thread_values`, `202_thread_turns` and `203_loop_over_changed_collection`.
  The last two fix where a thread's turn ends and that an element assigned during a loop does not
  reach it, which this engine always did and the JavaScript runtime did not. `LoopMemoryTest`: a loop
  does not keep what its body puts into the loop variable.

## 0.62.0

**Spec v0.47.0 — a module can import other modules.** No grammar change (194 conformance fixtures;
`200_nested_imports` is new). An imported source could not contain imports.

- **An imported source can have imports of its own**, to any depth, under aliases only that source
  sees. All of them are resolved, parsed and validated before the first statement, by `--check` too,
  and an error in a module's import names that module's source, line and column.
- **A run has one instance of each module/version**, whoever imports it: `config::init(...)` in the
  entry is seen by every module that imports `config`.
- **A circular import is refused before the first statement**:
  `Circular import: report -> util.config -> report`.
- **For hosts:** the `ModuleResolver` is asked for the modules' imports too, once per
  `ModuleRequest` in a run. A request without a version and one that names the version it resolved to
  are two requests.
- **In a session** (REPL, `Engine.Session`), a module imported later joins the ones already loaded,
  and shares the instance of a module they have. Importing under a bound alias still loads the
  current content with empty globals, and with it the modules only that one used. The other modules
  of the session that use a module loaded again get the new instance; one that uses it in an older
  version stays on that version.
- **Tests:** fixture `199_list_dir_options` runs the threads of its last block one at a time
  (`limit 1`). Calls to file functions run side by side, the check of their arguments included, so
  the order of the error lines varied and the test could fail with nothing wrong. No runtime change.

## 0.61.0

**Spec v0.46.0 — `LIST_DIR`: options for types and hidden entries.** No grammar change (193
conformance fixtures; `199_list_dir_options` is new, `140_list_dir_pattern` asks for hidden
entries where it lists them). `LIST_DIR` and `LIST_DIR_NAMES` listed everything, and a script that
wanted only folders, only files, or no hidden entries filtered in a loop.

- **Behavior change: hidden entries are left out.** An entry whose name starts with a dot is listed
  only with `{"hidden": true}`, whatever the pattern: `LIST_DIR(path, ".env*")` gives an empty
  array.
- **Both take an options object as their last argument**:
  `LIST_DIR(".", "*.png", {"type": "file", "hidden": true})`. `type` is `"file"`, `"dir"` or
  `"link"`, or several separated by commas (`"dir, file"`), and is compared with the `type` the
  listing gives — to `LIST_DIR_NAMES` every link is a `"link"`. The options need no pattern before
  them: `LIST_DIR(path, {"type": "dir"})`.
- An unknown type or option is an error Result
  (`LIST_DIR() unsupported type 'folder' (use file, dir or link)`,
  `LIST_DIR() unsupported option 'hiden' (use type or hidden)`). Options that are not an object, a
  `type` that is not a string and a `hidden` that is not a boolean are runtime errors. A third
  argument used to be ignored.
- Host API: unchanged. A `PlatformProvider` still lists every entry, hidden ones included; the
  built-in applies the options to what it lists.
- Tests: fixture 199, `ListDirTest` (links under both functions, the same listing through the v1
  provider, a provider that only lists).

## 0.60.0

**Spec v0.45.0 — a thread's progress: `PROGRESS`.** No grammar change (192 conformance fixtures;
`198_progress` is new). A monitor saw that a worker was running and the newest line of its `SHELL`
command, but not how far the worker's own code had come, and a host saw only a thread's state.

- **`PROGRESS(value)`** keeps `value`, any value, as the progress of the thread that calls it, in
  place of the one before, and returns `{}`. It takes exactly one argument:
  `PROGRESS() requires a value argument`.
- **The monitor's thread information has a `progress` field** after `state` — the value the worker
  gave last, `{}` until it has given one, still there after the worker has ended. A monitor that
  prints, compares or loops over the whole object meets the new field.
- **In a monitor body `PROGRESS` is the progress of the thread that runs the block**: a worker of
  an outer block, whose monitor then reads it, or the main thread.
- **Outside a `multi` block it is the main thread's progress**, which no monitor reads.
- Host API:
  - `Interpreter.ThreadObserver.progress(id, value)`, a default method that does nothing, is
    called at every `PROGRESS` — `id` 0 for the main thread.
  - The façade's `ThreadContext` has a `progress` field, and each `PROGRESS` reaches the
    listener as `SchedulerListener.onThreadUpdated`, which the façade had never called. The
    event that ends a thread still carries its last progress.
  - `PROGRESS` is an interpreter-dispatched name: `Engine.registerExternal("PROGRESS", ...)` is
    refused, and `BuiltinFunctions.knownFunctionNames()` lists it.
- Tests: fixture 198, `ProgressTest` (modules, a monitor inside a monitor, a block without a
  result variable), `FacadeTest.progressReachesTheHostListener`.

## 0.59.0

**Spec v0.44.0 — file encodings: the list is closed.** No grammar change (191 conformance
fixtures; `197_file_encodings` extended). Spec v0.43.0 let a runtime know more encodings than the
six every runtime knows, and this one did: every charset of its JDK that keeps ASCII as it is,
under any of the JDK's aliases. The Rust runtime and the JavaScript playground took other sets,
so which names a script could use depended on where it ran.

- **Behavior change: the six encodings are the only ones, under the spec's eleven names** —
  `UTF-8`/`UTF8`, `US-ASCII`/`ASCII`, `ISO-8859-1`/`LATIN1`, `windows-1252`/`CP1252`, `EUC-KR`,
  `CP949`/`MS949`, in any letter case. A name 0.57.0 and 0.58.0 took and this release does not is
  the error it is for any unknown name, `READ_FILE() unsupported encoding 'Shift_JIS'` (from
  `FILE_LINES`, a runtime error):
  - another encoding — `Shift_JIS`, `EUC-JP`, `GBK`, `GB18030`, `Big5`, the other `ISO-8859` and
    `windows-125x` code pages, `KOI8-R`, `CP932`, `CP950` and so on;
  - another name for one of the six — `l1`, `ISO8859-1`, `8859_1`, `euckr`, `euc_kr`, `ksc5601`,
    `ks_c_5601-1987`, `windows-949`, `x-windows-949`, `ibm-1252`, `646` and the JDK's other
    aliases.
  A file in an encoding that is not in the list is still read and written back byte for byte as
  `ISO-8859-1`.
- Letter case is ASCII's: `latin1` and `LaTiN1` are `LATIN1`, and a character that only Unicode
  case mapping turns into a letter (`ſ`, `ı`) is not one.
- Host API: `TextEncoding.of(name)` returns null for every name outside the list.
- Tests: fixture 197 (ten more names that are not taken), `TextEncodingTest`
  (`noOtherEncodingAndNoOtherNameIsTaken`: charsets the JDK has, the JDK's aliases of the six,
  near misses, letter case).

## 0.58.0

**The debugger front ends catch up with script mode: `--show-shell` under `--dap`, `--show-result`
under `-i` and `--dap`, and values shown as JSON.** No language change (191 conformance fixtures).

- **`propertee2 --show-shell --dap`.** What `SHELL` commands print goes out while they run, as
  `output` events of category `stderr` — the place script mode's stderr has in a DAP client. Until
  now the DAP server ignored the option, so a debugged script showed a command's output only when
  the script printed it. What `SHELL` returns and the script's own output are the same either way.
- **`--show-result` under `-i`, in the REPL, and under `--dap`.** A script the session runs — the
  `-i` one, `:run`, `:debug`, or the one a DAP client launches — is followed by its result as one
  line of JSON, the line script mode prints: the top-level `return` value, else the `result`
  global, else `{}`; after a failure, the value an `onerror` handler returned, when one ran. In
  the REPL the line takes the place of the script's echo; typed input is echoed as before. Until
  now the option was refused with `-i` and ignored under `--dap`. It still does not go with
  `--result-only` or `--check`, and the usage error says so:
  `--show-result cannot be combined with --result-only or --check`.
- **Both options are read from the command line `--dap` is on**, not from the launch request: an
  IDE keeps them among the runtime's arguments (`propertee.runtime.args` in the VS Code
  extension), where its plain run of the script finds them too. `--dap` is now parsed like the
  other options instead of ending the parse, so an unknown option after it is a usage error.
- **A value a person asks for is shown as JSON.** The REPL's echo, the `debug>` prompt's,
  `:vars`, `:globals`, `f returned ...`, and the DAP server's `evaluate` results and variable
  values were in the form `PRINT` gives a value — a string bare, and single quotes around one
  inside an array or an object, so `a = {"test": "hello"}` came back as `{ "test": 'hello' }`. They
  are now what a script writes and `JSON_FORMAT` gives: `{"test":"hello"}`, `"hello"`, `[1,"two"]`.
  `PRINT` and `TO_STRING` are the language's and are unchanged. `{}` is still not echoed.
- **Host API: `Engine.Session.result()`** — what the last `eval` left for its host, as
  `Engine.Outcome.result()` gives it for a whole run. A top-level `return` is now each snippet's
  own: one an earlier snippet of the session hit no longer counts for a later one.
- The usage line reads `[--show-shell] [--show-result] [-i | --result-only | --check]`. The Rust
  runtime's CLI, which mirrors this one's texts, has not caught up.
- Tests: `DapTest` (values as JSON, `--show-shell` events, `--show-result` after the output, after
  a handled failure and after a plain one), `ReplTest` (echo, the debugger's displays,
  `--show-result` for each script a session runs), `CliTest` (`-i --show-result`),
  `EngineSessionTest` (`result()`).

## 0.57.0

**Spec v0.43.0 — file encodings: text files that are not UTF-8.** No grammar change (191
conformance fixtures; `197_file_encodings` new). `READ_FILE`, `READ_LINES`, `FILE_LINES`,
`WRITE_FILE`, `WRITE_LINES` and `APPEND_FILE` take the file's encoding as their last argument —
`READ_FILE(path, "EUC-KR")`, `WRITE_FILE(path, text, "EUC-KR")`, `READ_LINES(path, "CP949")` — so
a file an older system wrote can be read, changed and written back as it was, or converted by
writing it with another encoding. Until now every text file was UTF-8: such a file failed to read
with `Input length = 1`, and nothing could be written for such a system to read.

- **The encodings.** `UTF-8` (the default; naming it changes nothing), `US-ASCII`, `ISO-8859-1`,
  `windows-1252`, `EUC-KR` and `CP949` are the spec's; this runtime also takes every other charset
  of its JDK that writes ASCII as ASCII (`Shift_JIS`, `GBK`, `Big5`, ...), by any JDK alias and in
  any letter case. `ISO-8859-1` reads any file and writes it back byte for byte. `UTF-16`,
  `UTF-32`, EBCDIC and the ISO-2022 family are not taken, and neither is a name that is none:
  `READ_FILE() unsupported encoding 'UTF-16'`, an error Result (a runtime error from `FILE_LINES`).
- **`CP949` is Windows' code page 949**, as are `CP932` and `CP950` theirs. The JDK gives these
  three names to IBM's code pages — its `Cp949` reads the byte 0x5C as a won sign and has none of
  the Hangul syllables Windows added to EUC-KR — so the runtime maps them itself. `MS949` and
  `windows-949` name the same encoding.
- **Nothing is replaced or left out.** A file that is not valid in its encoding is an error
  Result naming the first line that is not: `READ_FILE() cannot read '/data/legacy.txt': line 3 is
  not valid EUC-KR` (from `FILE_LINES`, its runtime error when the loop reaches the line). Text
  with a character the encoding has no bytes for is not written, and the file stays as it was:
  `WRITE_FILE() cannot write '/data/out.txt': '한' (U+D55C) is not in ISO-8859-1`.
- **The same now holds for UTF-8.** In the CLI, `READ_FILE`, `READ_LINES` and `READ_JSON_FILE` of
  a file that is not valid UTF-8 returned the JDK's `Input length = 1`; they return
  `READ_FILE() cannot read '...': line 3 is not valid UTF-8`. `READ_LINES` looks only at the lines
  it returns, so a line outside its window that is not valid no longer fails the call.
- **The v1 provider (TeeBox) reads UTF-8 as the spec has it — two changes for the scripts of a
  host that runs on it.** `platform.DefaultPlatformProvider` read through an `InputStreamReader`,
  which puts U+FFFD in place of bytes that are not valid UTF-8, so a file in another encoding
  came in damaged and the call succeeded; `READ_FILE`, `READ_LINES` and `READ_JSON_FILE` now
  return the error Result above. And it had no whole-file read, so `READ_FILE` was put together
  from the file's lines: `\r\n` came back as `\n` and a final line terminator was dropped. It now
  returns the content as it is — **a script that used a one-line file's content as it came
  (`UNWRAP(READ_FILE(f)) == "v1.2.3"`) now gets its `\n` as well and should `TRIM` it.** The v1
  interface gains `readFile(path)`, a default method that still gives the lines joined, for a
  provider written before it; `DefaultPlatformProvider` overrides it. A v1 provider reports
  invalid text as a `RuntimeException` whose cause is a `TextEncoding.Mismatch`, which the façade
  passes on. Its `readAt` now says `File not found: <path>` for a missing file, as its other
  methods do.
- **A last argument that was ignored is now read.** `WRITE_FILE(path, text, 5)` wrote the file and
  is now a runtime error (`WRITE_FILE() requires a string argument`), and a string there is taken
  as an encoding. In `READ_LINES` the encoding is the last argument wherever that is —
  `READ_LINES(path, "EUC-KR")`, `READ_LINES(path, 2, 10, "EUC-KR")`.
- **Host API.** `value/TextEncoding` — `TextEncoding.of(name)`, `decode(bytes)`, `encode(text)`,
  and `TextEncoding.Mismatch` for bytes or text that do not fit. UTF-8 still goes through a
  provider's text methods; another encoding is decoded and encoded by the runtime, read through
  `readAt` and written through the new **`writeBytes(path, bytes, append)`**, a default method on
  both `PlatformProvider` interfaces that writes the file directly. **A provider that virtualizes
  or restricts files must override `writeBytes`**, as it does `readAt`. `value/LineReader` takes
  an encoding, can read to the end of a stream of unknown size (`TO_END`), and gives a
  `READ_LINES` window (`LineReader.window`); `LazyLines.of(path, io, encoding)`.
- Tests: fixture `197_file_encodings`, `TextEncodingTest`, `FileEncodingTest` (both providers
  write the same bytes and read UTF-8 strictly and exactly; `FILE_LINES` errors; which provider
  methods a call reaches; a v1 provider without `readFile`), `FileIoErrorTest`.

## 0.56.0

**Spec v0.42.0 — `LIST_DIR` and `LIST_DIR_NAMES` take several name patterns in one.** No grammar
change (190 conformance fixtures; `196_list_dir_patterns` new). `pattern` can hold several
patterns separated by `,` or `;` — `LIST_DIR("/some", "*.txt, *.png")` — and an entry is kept when
its name matches any one of them, listed once and sorted by name. Until now a script wrote the
brace form `"*.{txt,png}"`, which fits only patterns that differ in one piece, or listed the
directory twice.

- **Spaces next to a separator belong to neither pattern**, so `"*.txt, *.png"` reads as
  `"*.txt,*.png"`; anywhere else a space is a character of the name. Inside `{...}` a comma still
  separates alternatives and `;` is a character, and inside `[...]` both are characters.
- **`\,` and `\;` match the characters themselves.** This is the one thing that changes for an
  existing script: a pattern that used `,` or `;` outside braces and sets to match that character
  in a name now holds two patterns.
- **One of them left empty** (`"*.txt,"`, `"a;;b"`) is an error Result,
  `LIST_DIR() pattern holds an empty pattern: *.txt,`. One that is not well formed is named alone:
  `LIST_DIR() invalid pattern [a-: Missing ']`. A pattern with `/` is refused whole, as before.
- **Host API: `host/NamePattern`.** `NamePattern.split(pattern)` gives the patterns and
  `new NamePattern(pattern).matches(name)` matches a name against any of them, each read by the
  file system's own glob matcher as a single pattern always was. `DirListing` and the default
  `listDir(path, pattern)` of both `PlatformProvider` interfaces use it, so TeeBox's provider lists
  the same way. A provider that overrides `listDir(path, pattern)` and matches names itself still
  receives the script's string as it is and must read it the same way.
- Tests: fixture `196_list_dir_patterns`, `NamePatternTest`, `ListDirTest` (both providers list
  the same; a provider that only lists filters by several patterns).

## 0.55.0

**`propertee2 --show-result script.tee`: the run as usual, then its result.** No language change.
The script runs as it does without the option — its `PRINT` output, the `Runtime error:` line and
the exit code are the same — and once it ends, the line `--result-only` would print becomes the
last line of stdout: the result as one line of JSON (the top-level `return` value, else the final
`result` global, else `{}`). A run that fails adds nothing, unless an `onerror` handler ran: then
the value it returned is added. `--show-shell` goes with it; `-i`, `--result-only` and `--check`
do not (bad usage, exit code 2). The Rust runtime has no such option yet, so the two usage texts
now differ by it.

- Tests: CLI `CliTest` (`showResultPrintsTheResultAfterTheOutput`,
  `showResultKeepsDiagnosticsAndErrorsWhereTheyAre`,
  `showResultAfterAFailurePrintsTheOnerrorHandlersValue`, `showResultIsACommandLineOption`);
  `CheckTest.helpShowsTheOption` reads the new usage line.

## 0.54.0

**`propertee2 --check script.tee`: check a script without running it.** No language change. It
does what a run does before the script's first statement — read it, parse it, apply the load-time
rules, and resolve, parse and check its imports — and stops there. Nothing is printed and the exit
code is 0 when the script would run; otherwise the error the run would stop with goes to stderr,
in the run's own words (`propertee2: <file>: syntax error at …`,
`Runtime error: Runtime Error at line L:C: …`), with exit code 1, and stdout stays empty. Errors
only running finds (an unknown function, a type error, an all-uppercase function name in the
script itself) are not reported. `--module-root` resolves the imports as in a run, and `-p` is
still refused when it is not a JSON object; `-i` and `--result-only` do not go with it (bad usage,
exit code 2). The option came first in the Rust runtime (propertee2-rust 0.6.0); the two agree
byte for byte, usage text included.

- **`Engine.check(source)`**, the same check for a host: returns when a run would start, otherwise
  throws what that run would be refused with — `Parsing.SyntaxException` or `TeeError`. Nothing
  runs, no host function is called, and no props are involved.
- Tests: `EngineCheckTest` (nothing runs; errors only running finds pass; imports and host
  restrictions refused as a run refuses them), `ConformanceTest.checkAgreesWithTheRunOnEveryFixture`
  (six fixtures are refused at load, each with the run's own error), CLI `CheckTest`.

## 0.53.0

**Spec v0.41.0 — `null` is the empty object.** Breaking. `null` was a seventh type: a function
could return it, it equalled only itself, and it failed wherever it was used, so a script that
read JSON checked for it before every use. It is now the empty object `{}`, written the way JSON
writes it (189 conformance fixtures; `192_null_empty_object` and `193_error_null_as_object` new,
and two that pin what did not change).

- **Whatever works on `{}` works on `null`**, with the same answer: `null == {}` is `true`,
  `TYPE_OF(null)` is `"object"`, `LEN(null)` is `0`, `KEYS`, `VALUES` and `ENTRIES` give `[]`,
  `HAS_KEY(null, "k")` is `false`, a loop over it runs zero times, and `MERGE` and `REMOVE_KEY`
  take it. Each was a runtime error. What fails on `{}` fails on `null` with the same message,
  which now names an object: `Condition requires a boolean value. Got object` (was `Got null`),
  `'otherwise' needs a Result, but x is an object` (was `x is null`). `Cannot iterate over null`
  is gone.
- **A member can be written into it**: `a = null`, then `a.name = "Alice"`, gives
  `{ "name": 'Alice' }` — an ordinary object in the place that held `null`, be it a variable, a
  member or an array element. It was `Property 'name' does not exist`.
- **Only how it is written out differs.** Display and JSON write `null`, and the writing stays
  with the value through assignment, arguments, return values and containers, so JSON round-trips
  as before, copied member by member too. What the language makes is `{}`: a missing argument, a
  bare `return`, `MERGE(null, null)`. An `onstop` block that returns `null` returns nothing, as
  one that returns `{}` does, and the entry holds the stop's message.
- **Host API: `JsonNull.NULL` is now a `Map`** — an immutable one with no entries. It is still
  the one object, so a host that compares with `==`, or registers a serializer for the class, sees
  no change, and a run's result for `return null` is still `JsonNull.NULL`.
  `Values.typeName` gives `"object"` for it, `Values.valuesEqual(JsonNull.NULL, {})` is `true`,
  and `Values.deepCopy` and `Values.materialize` pass it through. A host that asks
  `instanceof Map` before it asks for `JsonNull` now takes it for an empty map, and a `put` into
  it throws `UnsupportedOperationException`.
- **A member written into `null`** is the one place the interpreter treats it apart:
  `Interpreter.assign` learns where the container is held (`Held`: a scope and a name, an object
  and a key, or an array and a position) and puts an ordinary object holding the member there.
  Access expressions on the way are evaluated once, as before.
- **CLI:** unchanged for `null` — the REPL echoes it (it does not echo `{}`), `-p null` is
  refused, and `--result-only` prints `null` for `return null`.
- **Fixtures:** `93_null_literal`, `94_json_null_roundtrip`, `95_error_null_condition` and
  `96_error_null_member` follow the rule; `180_error_get_arguments` asks `HAS_KEY(true, "k")`
  where it asked `HAS_KEY(null, "k")`, which is `false` now.
- **Two fixtures pin what this runtime already did**, and no fixture said — the JavaScript
  runtime had drifted on each: `194_value_text` (what `TO_STRING` gives is what `PRINT` writes,
  for an array and an object too; string concatenation and a computed key `obj.$k` use that text)
  and `195_error_operand_types` (the type-error messages of the operators, of a loop and of the
  array functions, with types as `TYPE_OF` names them; a variable that is not defined as a
  computed key).

Migration: nothing fails at load. `x == null` is `true` for `{}` as well, and
`TYPE_OF(x) == "null"` is never `true`; a script that told the two apart asks
`JSON_FORMAT(x) == "null"`. A script that relied on an error to stop at a `null` — a loop over
it, `LEN` of it — goes on with nothing.

## 0.52.1

**A thread's own stop is no longer lost when its function returns** (spec v0.40.0, a rule stated
after 0.52.0 — no new spec version; 185 conformance fixtures, `191_stop_thread_at_return` new).
Found while porting 0.52.0 to Rust.

- **The end of a thread's function is a stop point** (spec v0.40.0, stated after the release).
  A stop asked for before the function ends — by the thread itself, in its last statement or in
  its `return` — was lost: `return STOP_THREAD("me", "giving up")`, `otherwise return
  STOP_THREAD(...)`, a `return` inside an `if` after the call, or a called function returning
  `STOP_THREAD(...)` ended `"done"` with `ok` true, no reason and no `onstop` block, and
  `thread a: STOP_THREAD("a")` ended `"done"`. Now the thread ends stopped: what the function
  returned is dropped, and with `STOP_THREAD` its `onstop` block runs in the scope the `return`
  left (`Scheduler.stopPoint()`, called at the end of the thread function's call and after a
  built-in thread function). Stops from other threads, the monitor or the host were never lost:
  the thread checks them when it is handed the baton. The end of an `onstop` block is a stop point
  too: a block that asks for its own `KILL_THREAD` in its `return` — `return [KILL_THREAD("me"),
  5]` — left `[ {}, 5 ]` as the entry's value; now what it returned is dropped and the entry holds
  the STOP's message. An error in the statement that asked for the stop still ends the thread in
  that error. Fixture `191_stop_thread_at_return` (185 in all).
- **Tests:** fixture `190_stop_thread_reason` also pins that a `KILL_THREAD` ending a running
  `onstop` block, with a reason of its own, and an error in the block both leave the entry the
  message of the `STOP_THREAD` the block ran for — what 0.52.0 already does, and what the spec
  now says (its `onstop` section had kept `{}` from v0.39.0).

## 0.52.0

**Spec v0.40.0 — `onerror` and `onstop`: one word each, naming what happened.** Breaking at the
grammar level. `on error` and `on stop` were `on` followed by a name, so the grammar took any word
there (`on test do`) and only the load-time check refused it; a tool that checks the syntax
without loading the script saw nothing wrong.

- **Grammar:** `K_ONERROR` (`onerror`) and `K_ONSTOP` (`onstop`) replace `K_ON`; `errorHandler`
  and the new `stopHandler` take an optional `name`. The parser refuses `on error do`, `on stop do`
  and `on test do` (`Parsing.SyntaxException`). `on` is no longer reserved: a variable named `on`
  and `config.on` work again.
- **The name receives what happened:** `onerror e do` binds `e` — a global, as the handler is
  top-level code — to `{message, line, column, source}`; `onstop s do` binds the local `s` to
  `{message}`: `Stopped by thread 'k'`, `Stopped by the monitor`, `Stopped by the host`, or
  `Stopped because thread 'k' was stopped`. The name may be left out.
- **`STOP_THREAD(keys, [reason])` / `KILL_THREAD(keys, [reason])`:** `keys` is one key or an array
  of keys, all stopped in the one call (a loop of calls lets a waiting thread be admitted between
  two calls); `reason`, coerced as `FAIL` coerces, is the stop's message and reaches nested blocks.
  `STOP_THREAD("a", "b")` now stops `a` for the reason `"b"`. New errors: `… requires a thread key
  or an array of keys` (no argument; was `… requires at least one thread key`, which an empty
  array now gives), `… takes at most 2 arguments`.
- **A stopped entry says why:** its value is what the `onstop` block returned, unless that is `{}`
  — then, as for a killed thread, one stopped before it started or one with no block, the stop's
  message (was `{}`). The host listener's `result` and the observer's value follow.
- **`_ERROR` is gone:** the runtime no longer sets it.
- Load checks: `'onerror' must come right after the imports`, `A script can have only one
  'onerror'`, `'onstop' must come at the end of a function`, `A function can have only one
  'onstop'`; `Expected 'error' or 'stop' after 'on'` is gone.
- Comments, the CLI's `--help` and the docs say `onerror`/`onstop`.

Fixtures: `189_handler_names` and `190_stop_thread_reason` new; `170_error_on_error_name`
removed (now a syntax error); the others use the new words and key arrays, and
168/169/181/182/183/184/185/186/187/188 have new expected text (184 in all). `OnErrorTest` +2.

- **Docs:** this repository no longer keeps `docs/LANGUAGE.md`, its runtime-annotated copy of the
  spec (user decision: the implementations keep no copy and point to the spec). The README links
  to [`LANGUAGE.md`](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md) in the ProperTee
  repository. The copy's runtime notes and Java host examples moved to `docs/runtime-notes.md`,
  each under the name of its spec section and linked to it, with a table of the release that
  implemented each spec version.

## 0.51.0

**Spec v0.39.0 — stopping a thread: `STOP_THREAD`, `KILL_THREAD` and `on stop`.** Two new
built-ins and a block at the end of a function; no grammar change. A thread could not end another:
when one job of a `multi` block failed, the jobs that depended on it still started, and one that
was running could only be waited for.

- **`STOP_THREAD(key, ...)`**, in a `multi` worker or a monitor, ends threads of the block. One
  waiting for its turn under `limit` never starts and takes no slot; a running one ends at its next
  stop point — the end of a statement or of a loop iteration, a `SLEEP` at once, a `SHELL` command
  killed; a host function or HTTP call finishes first — after its function's `on stop` block.
- **`KILL_THREAD(key, ...)`** ends them the same way without the block, and ends a block that runs.
- **`on stop do ... end`**, the last statement of a function body, runs in the function's scope as
  the stop left it when `STOP_THREAD` ends the thread the function runs. `return value` gives the
  entry its value: `{status: "stopped", ok: false, value}`. A function called the ordinary way never
  runs it. An error in it is reported as `[THREAD ERROR]`; the entry stays stopped.
- A thread waiting at a `multi` block of its own passes the stop to that block's workers and ends
  once they have; the block's watchdog still runs its final iteration.
- Errors: `STOP_THREAD() can only be used in a multi worker or monitor`,
  `STOP_THREAD() no thread 'x' in this multi block`, `STOP_THREAD() keys must be strings or
  integers`, `STOP_THREAD() requires at least one thread key`; at load, `'on stop' must come at
  the end of a function`, `A function can have only one 'on stop'`.
- **Changed:** `on` followed by a word other than `error` or `stop` is refused with
  `Expected 'error' or 'stop' after 'on'` (was `Expected 'error' after 'on'`). `STOP_THREAD` and
  `KILL_THREAD` join the interpreter-dispatched names, so registering an external under either is a
  host-API error.
- **Host API:** `ThreadState.STOPPED`, reported through `SchedulerListener.onThreadCompleted`
  with the entry's value as `result`; `Interpreter.ThreadObserver.stopped(id, value)` (defaults to
  `error` for an observer that does not know it); `Result.stopped(value)`;
  `Builtins.Interrupts`, through which the interpreter ends a stopped thread's SHELL command;
  `ProperTeeInterpreter.stopThread(threadId, kill)` (and `Interpreter.stopThread`), with which a
  host stops or kills one worker from outside the run — thread-safe, carried out on the baton by a
  short-lived fiber (`Scheduler.runOnBaton`); false for an ended worker, the main thread or an
  unknown id.
- **CLI:** `SimpleTaskRunner.killTask` (and `shutdown`) now kill the command's process tree, not
  only `/bin/sh`: `sh -c "a; b"` runs `a` as the shell's child, which outlived the kill.
- A stop of the whole run is unchanged: it ends every thread at once and runs no `on stop` block.

Fixtures 181–188 (183 in all): `181_stop_thread`, `182_kill_thread`, `183_on_stop_scope`,
`184_stop_nested_multi`, `185_stop_from_monitor`, `186_error_stop_thread_arguments`,
`187_error_on_stop_place`, `188_error_on_stop_twice`; `170_error_on_error_name` has the new
message. New `StopThreadTest` (4), `FacadeTest` (+3).

## 0.50.0

**Spec v0.38.0 — data that may not be there: `HAS_KEY` follows keys, and `GET`.** One new built-in
and a wider `HAS_KEY`; no grammar change. Finding out whether `a.b.c.d` can be read took a check
at every level, because `HAS_KEY` looked at one object and failed on anything else, and reading a
member that is not there is a runtime error, which `otherwise` does not take.

- **`HAS_KEY(obj, key, ...)`** follows several keys into nested data and is `true` only when every
  step is there. A step into a number, a string, a boolean or `null` gives `false`, not an error.
- **`GET(obj, key, ...)`** reads the same way and returns a Result: `ok` with what is there — an
  object or an array included, as a copy — or `error` naming the first step that is not there
  (`GET() b.c.d does not exist`). `timeout = GET(config, "http", "timeout") otherwise 30`.
- A string key names a member of an object; an integer key is a position in an array, from 1, and
  on an object the member of that number. `obj` may be an array. A string is not looked into.
- The arguments are checked before the first step, so a wrong one is an error whatever the data
  holds: `GET() argument must be an object or an array`, `GET() keys must be strings or integers`.
- **Changed for existing `HAS_KEY` calls:** arguments after the second were ignored
  (`HAS_KEY(a, "b", "c")` answered for `"b"` alone) and are now followed; an array as `obj` and an
  integer as `key` were runtime errors and now give an answer; the two remaining errors have new
  text (they were `HAS_KEY() argument must be an object` and `HAS_KEY() requires a string
  argument`).
- `TeeFormat.member(key)` is public: how a key is written in a place (`b."unit price".2`).

Fixtures 178–180 (175 in all, byte-identical with the JavaScript runtime): `178_has_key_path`,
`179_get`, `180_error_get_arguments`. `BuiltinsTest` (+1).

## 0.49.0

**The debugger prompt can show the source: `:list` at `debug>`** (CLI and host API only — no
language or spec change). `:list` worked only at the `pt>` prompt; at a stop it was read as script
input and answered with a syntax error, so seeing the code around the stop meant leaving the
debugger.

- **`:list` (or `:l`) at `debug>`** shows the paused line with the five lines before and after
  it, and **`:list all`** the whole source. `>` marks the paused line and `*` a breakpoint line.
- The source is the one the paused statement is in — the script, an imported module, or the
  input a function was typed in — as it was when it was read, so a file changed during the run
  still lists with the line numbers the run uses. In a module no breakpoints are marked: `:b`
  sets lines of the session's own scripts and input.
- `:list` at `pt>` is unchanged (`:list [file]`, the whole file).
- `DebugFrame.sourceText()` gives a host the same text. The interpreter's frame is the only
  implementation here and in TeeBox; a host with its own `DebugFrame` must add the method.

Tests: `ReplTest` (+5: the lines around the paused one in the middle and at the end of a script,
the whole source with its breakpoints, the input a function was typed in, a module without the
script's breakpoints, an argument other than `all`), `DebugHandlerTest` (+1) and `ImportTest`
(+1: the source text of a stop in a snippet, in an earlier snippet's function, in a module).

## 0.48.0

**The CLI can show what `SHELL` commands print while they run: `--show-shell`** (CLI and
`SimpleTaskRunner` only — no language or spec change, and nothing changes without the option).
A command's output went only into the Result `SHELL` returns, so on a terminal nothing appeared
until the command had ended and the script printed it.

- **`propertee2 --show-shell script.tee`** (script mode and the REPL; not `--dap`) writes every
  command's output — stdout and stderr, as the command's bytes — to stderr while the command
  runs. What `SHELL` returns and what goes to stdout are the same with and without it, so
  `> out.txt` and `--result-only` keep working; a script that prints the value shows it twice on
  a terminal.
- It goes out in whole lines: the lines of commands running at the same time in a `multi` block
  follow one another instead of mixing (they are not marked with their command). A last line
  without a line break gets one, and a line longer than 64 KiB goes out in pieces.
- A program that collects its output before writing it to a pipe still shows it late — `python3`
  needs `-u`, for one.
- `new SimpleTaskRunner(OutputStream live)` gives an embedding host the same. A stream that
  cannot be written to stops being written to for that command; the output is still captured.
- TeeBox is not affected: it runs commands through its own runner, which records each task's
  output and shows it on the run page.

Tests: `ShellTest` (+6: output arriving while the command runs, the Result as it was, whole lines
from three commands running together, a long line in pieces, the line break after a last line
that went out in pieces, a stream that fails), `CliTest` (+4: stderr and stdout apart, with
`--result-only`, the option on the command line, the REPL).

## 0.47.0

**Function calls nest 64 deep, and a Java Error in a `multi` worker is that thread's error**
(runtime behaviour the spec leaves to the runtime — no language or spec change; the 172
conformance fixtures are byte-identical). Found from TeeBox: `THUMBNAIL` inside `multi` on a
server whose AWT could not start left the run completed with the entry still `"running"`, and
testing that showed a script alone could do the same, or fill the server's heap.

- **Call depth limit** (user decision: 64; `Interpreter.MAX_CALL_DEPTH`, fixed). Script function
  calls may be running 64 inside one another; the call that would be the 65th is a runtime error
  at that call: `Function calls exceeded maximum depth (64). Check for a function that calls
  itself without end.` It fails the run — `on error` runs — or the thread inside `multi`, like
  any other runtime error. There was no limit. A function calling itself without end ran until
  the Java stack overflowed. Where each call hands the baton over before the next one (a
  statement ahead of the call while another worker is ready, a `SLEEP`), the virtual thread's
  stack is set aside on the heap and does not overflow while that goes on: beside a busy worker
  it ran until the heap was full — 16 to 26 s at `-Xmx256m` — and the `OutOfMemoryError` then
  failed the unrelated worker too. A function that started itself as a thread did not end at all.
  - The count (`ExecContext.depth`) goes on into an imported function and into a `multi` worker,
    which starts at the depth of its block: a function cannot go deeper by starting itself as a
    thread. Built-in and host functions do not count. The handler of `on error` starts at 0.
  - 64 stays under the Java stack limit. Measured on a 1 MB thread stack (`-Xss1m`, the Linux
    x64 default), the stack overflowed after 589 levels of a plain recursion and after 94 where
    the call sits inside several blocks and operators; on 2 MB, after 1,023 and about 208.
  - `docs/LANGUAGE.md` §Recursion carries the runtime note. The spec says a script should not
    rely on a particular depth; the JavaScript runtime keeps its own.
- **A Java Error in a worker** (`Interpreter.runThreads`): the worker caught `RuntimeException`
  alone, so an `Error` out of its body — a host function whose class could not be initialized,
  a stack overflow — escaped it. The entry stayed `"running"`, nothing reached the run's stderr
  or the thread observer, and the run went on to complete. The worker now takes every failure
  of its body except an abort and a debugger quit as that thread's error: the entry is
  `{status: "error"}`, `[THREAD ERROR]` is written, and the observer sees the error. A Java
  Error's text names its type — `Runtime Error: NoClassDefFoundError: Could not initialize class
  …`, or the type alone when it has no message (`Runtime Error: StackOverflowError`). In the main
  flow a Java Error still ends the run through the host, and a `monitor` block is unchanged.

Tests: `CallDepthTest` (8: the 64th and 65th call, calls one after another, the handler after
the limit, a worker that calls itself beside another worker, a worker and a module going on from
the caller's depth, a loop of calls) and `FacadeTest.aHostFunctionsJavaErrorInAWorkerIsThatThreadsError`
and `aJavaErrorWithoutAMessageIsNamedByItsType`. With the limit switched off five of the eight
fail — the function that starts itself as a thread does not end within 30 s, and the worker that
calls itself ends as `StackOverflowError: Humongous stack chunk` — and both `FacadeTest` tests
fail on 0.46.1 with the entry `running`.

## 0.46.1

**An aborted run starts no new work** (host API fix; no language or spec change — the 172
conformance fixtures are byte-identical). Found from TeeBox: one cancel of a run inside
`multi ... limit K` left it RUNNING until every waiting worker had run its first statement, and
only a second cancel ended it sooner.

- **`multi ... limit K`** (`Interpreter.runThreads`): a worker that got the baton after the abort
  — admitted by a dying worker's `finally`, or spawned just before the abort — ran its first
  statement in full before it reached a checkpoint, so each waiting worker still did one `SLEEP`
  or started one `SHELL`. A checkpoint now runs ahead of the worker body: such a worker ends
  without running any of its statements. The admission chain is unchanged — every announced
  worker still reaches a terminal state, so the parent is never left waiting.
- **`Scheduler.sleep`** checks the abort flag under the lock before it registers the sleeper.
  `abort()` sets the flag and then drains the sleepers; a fiber that had passed its last
  checkpoint could register behind the drain and sleep its full time with nobody left to wake it.
- **`Scheduler.blocking`** checks the flag on entry: an aborted run starts no new host call.
  The flag was observed only when the call returned.

Tests: `CoopRuntimeTest.abortRightBeforeASleepIsNotLostForItsDuration` and
`abortRightBeforeABlockingCallSkipsTheCall`; `FacadeTest.abortedLimitMultiNeverStartsAWaitingWorkersBody`.
All three fail on 0.46.0.

## 0.46.0

**Spec v0.37.0 — `on error`, `otherwise`, and the rules that come with them** (user decision, on
the design draft ProperTee `docs/design-draft-on-error.md`, stage 1: a failure nobody planned for
stops the run, with one place to act on it; a failure the script expects is handled on the line
where it happens).

- **Grammar** (mildly breaking): `on` and `otherwise` are reserved words. `errorHandler`
  (`on error do ... end`), `otherwiseClause` and `fallback` (value, `continue`, `break`, `return`,
  a block that may name the failure) end an assignment, an expression statement or a `return`.
- **`otherwise`** (`Interpreter.otherwise`, `fallbackBlock`): the left side must be a genuine
  Result (`'otherwise' needs a Result, but TO_NUMBER() gave a number`); a failed or running one
  gives the fallback, computed only then; a Result fallback is unwrapped one level; a block must
  leave or, after an assignment to a variable, set it — itself, a `multi` setup in it included,
  not in a function it calls (`SetTracker`, per `ExecContext`: the variable's scope and the calls
  running) — else `The 'otherwise' block must …` at its `end`; the failure is `{message, value}`,
  bound by the loop-variable rule. The debugger's `eval` keeps the last expression's `otherwise`.
- **`on error`** (`Interpreter.failure`, `runHandler`): the error is reported first — through
  `Engine`/`Interpreter.setFailureReporter`, else `Runtime error: <report>` on the error sink —
  then the root definitions not yet reached run, `_ERROR` is set (`message`, `line`, `column` from
  1, `source`) and the handler runs as top-level code; an error in it is `[HANDLER ERROR] …`. The
  thrown `TeeError` carries `handler()` (`value/HandlerOutcome`: `RETURNED`, `FAILED`, `STOPPED`,
  with the value). A stop asked for before the error throws `AbortError` instead
  (`Coop.abortRequested`); one during the handler ends it as `STOPPED` — also when the stop then
  made a call in it fail — and the run stays failed. A value the handler or a snippet returns that
  cannot be read (a FILE_LINES array whose file changed) is an error in the handler, or the
  snippet's own error, with its position. A session snippet runs its own handler.
- **Load-time checks** (`interp/LoadChecks`, with the host restrictions in one document order, in
  `Engine`, sessions, modules and the v1 façade): `on error` right after the imports, at most once,
  naming `error`; a `return` value on the `return` line; `break`/`continue` inside a loop in the
  same function body — a function body and a monitor body start without one, a `multi` setup is
  no boundary. The runtime's leak paths for stray `break`/`continue` are now unreachable.
- **Error positions** (breaking for text comparisons): every runtime error has a position — a
  built-in's carries its call's (`invokeNamed`, PRINT/PRINTF included, reading a FILE_LINES array
  at its access), and one raised without a position gets its statement's. A host builtin's
  exception (`addRawBuiltin`, the façade's custom builtins) is a runtime error at its call, where
  it escaped as a Java exception and skipped the handler. `TeeError.positioned()`
  counts the column from 1 (`column()`; `col()` keeps ANTLR's 0). Syntax errors (`Parsing`,
  `ScriptParser`), `Engine.validate` lines and the REPL's debugger positions count from 1 too.
- **Monitor**: a `return` in the body ends that iteration (it silently skipped the remaining
  mid-run ticks); the interval is checked at `multi` entry with `limit`, before the setup (the
  workers started first).
- **CLI**: exit 1 after a runtime error, the error line still on stdout (was exit 0); exit 0 when
  the run completes, 2 for bad usage. `--result-only` prints the handler's value after a failure.
  DAP reports exit code 1 too. The façade's `ProperTeeError` carries how the handler ended:
  `handlerEnd()` (`RETURNED`, `FAILED`, `STOPPED`), `handlerResult()` and `handlerError()`, with
  `handled()`.
- Tests: new fixtures `163`–`177`; 59 updated, each change only a column counted from 1 (39) or a
  built-in's error gaining its call position (20); `interp/OnErrorTest`; façade tests for how the
  handler ended, stop timing and a host builtin's exception (in a worker, or after a stop); the
  control-flow leak tests now check the load-time refusal. 172 fixtures; core 564 + CLI 52 tests
  green.

## 0.45.0

**Spec v0.36.0 — numbers are finite; `SUM`, `MAX` and `MIN` take arrays** (user decision:
`Infinity` and `NaN` were never designed into the language, only leaked from IEEE 754 doubles, and
the runtimes disagreed on them — `FLOOR(NaN)` was `0` here and `NaN` in the JavaScript runtime, and
`NaN == NaN` was `true` here and `false` there — so they are stopped where they arise, as division
by zero always was).

- **Number overflow** (breaking): decimal `+`, `-`, `*`, `/`, `SUM` and
  `FLOOR`/`CEIL`/`ROUND`/`TRUNC` with digits fail with
  `Number overflow: the result is too large to represent` (`Values.NUMBER_OVERFLOW`,
  `Values.decimal`, `Interpreter.finite`) where they gave `Infinity`. `intResult` also refuses NaN,
  which it cut to `0`.
- **Host values are finite** (breaking for a host that passed one): a prop holding Infinity or NaN
  is a `TeeError` from the `Interpreter` constructor (a `ProperTeeError` through the façade), as is
  an injected `variables` global; an external's result holding one is an error Result and a raw
  builtin's a runtime error — `rates.2 is Infinity, which ProperTee numbers cannot represent`
  (`Values.hostNonFinite`). `globals()` javadoc says not to inject one. The JSON writers' guard
  (spec v0.32.0) stays, unreachable from a script.
- **`SUM`/`MAX`/`MIN` take arrays** (`Builtins.numbers`): each argument is a number or an array of
  numbers. `MAX()`/`MIN([])` fail with `MAX() requires at least one number`, which replaces
  `… requires at least one argument`.
- **`SLEEP`**: a negative duration fails with `SLEEP() duration cannot be negative` where it slept
  0 ms, and a non-number with `SLEEP() requires a number argument` where it said
  `SLEEP() requires a numeric millisecond argument` — the JavaScript runtime's messages.
- Tests: new fixtures `161_error_number_overflow` and `162_min_max_sum_lists`; `155_error_json_nonfinite`
  and `156_error_write_json_nonfinite` removed (a script cannot make such a number); 145, 148, 151
  and 152 updated; `InterpreterTest`/`FacadeTest.hostInfinityAndNaNAreRefused`; `BuiltinsTest`,
  `CliTest` and `FacadeHttpBuiltinTest` take the new errors. 157 fixtures; core 508 + CLI 52 tests
  green. 2,000 random expressions near the largest decimal gave the JavaScript runtime's results,
  apart from its known whole-decimal limit.

## 0.44.0

**Spec v0.35.0 — `JSON_PARSE` refuses numbers too large to represent** (user decision after a
review: `1e999` is valid JSON that no number can hold, and it came through as `Infinity` and failed
only when written back as JSON, far from where it came in; `TO_NUMBER` has refused it since spec
v0.25.0).

- **`JSON_PARSE` and `READ_JSON_FILE`** (mildly breaking): a numeral too large to represent gives
  an error Result naming the first one and where it is, through `TeeFormat.firstNonFinite`, as the
  JSON writers do: `JSON_PARSE() value.rows.2.size is a number too large to represent`
  (`Builtins.parsedJson`). A numeral too small to represent still reads as `0`.
- **`JsonParser` reads JSON as RFC 8259 writes it** (fix, breaking for JSON only this runtime took).
  A malformed number (`1e`, `1e+`, `--1`, `[1, 2e]`) or unicode escape (`\uZZZZ`, `\u41"`) escaped
  as a `NumberFormatException`, and nesting near 10,000 levels as a `StackOverflowError`, ending the
  whole run — in `JSON_PARSE`, `READ_JSON_FILE` and CLI `-p` alike — instead of giving an error
  Result. It also took `01`, `.5`, `1.`, `1.e5` and `-01`, any `Character.isWhitespace` space between
  tokens (U+000B, U+000C, U+001C–U+001F, U+2002, U+3000 …), raw control characters in a string, and
  a sign or a fullwidth digit in a `\u` escape; the JavaScript runtime refused them all. Only
  `TeeError` leaves the parser now.
- **Nesting is at most 1000 levels** (`JsonParser.MAX_DEPTH`):
  `Invalid JSON: nested more than 1000 levels deep at position 1000`, the same message and position
  as the JavaScript runtime.
- An `expected ','`/`expected ':'` error gives the position of the wrong character, where it gave
  the one after it.
- **Loop-limit hint** (the user's choice): every loop suggests `Use 'loop ... infinite do'`, the
  JavaScript runtime's form for a loop over an array or object. This runtime suggested
  `loop condition infinite do` for every loop, `FILE_LINES` streaming included.
- CLI: `-p` refuses a numeral too large to represent —
  `propertee2: -p value: props.x is a number too large to represent`, exit 2 — and a malformed one
  is a usage error instead of a stack trace.
- Tests: new fixtures `159_json_parse_strict` and `160_error_loop_limit_hint`; `value/JsonParserTest` (messages and positions, and
  50,000 mutated JSON texts that raise nothing but `TeeError`); `BuiltinsTest`, `FileIoErrorTest`
  for `READ_JSON_FILE`; `FileLinesTest` takes the new hint. 157 fixtures; core 506 + CLI 52 tests green. 15,000 mutated JSON texts gave
  the JavaScript runtime's results, apart from its known order of integer-like keys.

## 0.43.0

**Spec v0.34.0 — positions must be integers in range** (user feedback: a start of `0` or below
silently became `1`, so a mistake in working out a position went unnoticed, and the JavaScript
runtime did not even agree — `SUBSTRING("hello", -1, 3)` was `"hel"` here and `"h"` there).

- **`SUBSTRING(s, start, [length])` and `SLICE(arr, start, [count])`** (breaking): `start` must be
  an integer of 1 or more and `length`/`count` an integer of 0 or more — a whole decimal such as
  `2.0` will do — or the call fails with `SUBSTRING() start must be an integer of 1 or more`,
  `SUBSTRING() length must be an integer of 0 or more` (and `SLICE()` with `count`). This runtime
  clamped a start below 1 to 1, cut a fraction toward zero and treated a negative length as 0. A
  position past the end still gives less, so `SUBSTRING(s, p + 1)` after the last character is
  `""`. A start that is not a number now gets the same message, where it was
  `SUBSTRING() requires numeric arguments`. `Builtins.clamp` is replaced by `span`/`position`.
- **An array or string index must be an integer** (breaking), when reading and when assigning:
  `a.$i` with `i = 1.5` fails with `Array index must be an integer`, where it was cut to `1`. A
  string index error says `String index …` — `String index out of bounds`,
  `String index must be a number`, `String index must be an integer` — where a string got the
  array's messages.
- **`RANDOM(min, max)` gives every integer** (fix, from an independent review): it scaled
  `Math.random()`, which steps by 2 once the span passes 2⁵³, so
  `RANDOM(-9007199254740991, 9007199254740991)` gave only odd numbers. It now draws with
  `ThreadLocalRandom.nextLong(lo, hi + 1)`, every integer equally likely.
- **Host globals get their integer box** (fix, from the same review): `ProperTeeInterpreter.variables`
  went into the run as is, so a host `Long` past the range reached integer arithmetic —
  `Long.MAX_VALUE + Long.MAX_VALUE` wrapped around to `-2` and `-Long.MIN_VALUE` stayed negative.
  Each value is now copied with `Values.deepCopy`, nested ones included, as props already were, so
  a `Long` past the range is a decimal. `Interpreter.globals()` and `Engine.Session.globals()` stay
  the live maps; their javadoc says to pass an injected value through `Values.deepCopy`.
- Tests: new fixture `158_error_positions`; `157_integer_range_builtins` uses a start past the end
  instead of a negative one; `BuiltinsTest.substringAndSlicePositionsAreIntegersInRange`,
  `InterpreterTest.anIndexIsAnIntegerWhenReadingAndWriting`,
  `FacadeTest.injectedGlobalLongsGetTheirIntegerBox`, and `BuiltinsTest.timing` checks that the whole
  range gives both even and odd numbers. 155 fixtures; core 498 + CLI 52 tests green.

## 0.42.0

**Spec v0.33.0 — integers up to 9,007,199,254,740,991** (user feedback: 32-bit integers could not
hold terabyte sizes, so a script had to start a total at `0.0`, which people who are not
programmers have no reason to know; the user chose 53 bits over arbitrary precision).

- **The integer range is ±(2^53 − 1)** (mildly breaking). Literals, `+`, `-`, `*`, `SUM` and
  `FLOOR`/`CEIL`/`ROUND`/`TRUNC` without digits are checked against it; unary minus and `ABS` no
  longer overflow, since the range is symmetric. Every integer in it is exact as a `double`, so
  `==`, comparison, `SORT`, `FORMAT`/`TEXT` and display stay exact without change. `SUM` of integers
  checks its running total, as `+` does, so both runtimes agree on every total.
- **The errors name the limit**: `Integer overflow: the result is outside ±9,007,199,254,740,991`
  and `Integer literal out of range: 9007199254740992 is larger than 9,007,199,254,740,991` (were
  `Integer overflow` and `Integer literal out of range: …`).
- **Host API.** An integer is boxed as an `Integer` when it fits 32 bits, as before, and as a `Long`
  beyond (`Values.integer(long)`; `Values.isNumber` accepts `Long`, the new `Values.isInteger` tells
  integers apart, and `Values.MAX_INTEGER`/`fitsInteger`/`INTEGER_OVERFLOW` hold the range). A host's
  `Long` is now an integer: `Values.deepCopy`, which external results and injected properties pass
  through, boxes one inside the range and turns one beyond it into the nearest `Double`
  (`Values.fromLong`); before, a `Long` was not a number at all. The v1 façade's raw builtins
  (`Interpreter.addRawBuiltin`) now deep-copy their return value the same way, so no `Long` past the
  range reaches a script. Values that were a `Double` past 32 bits — `MILTIME()`, `FILE_INFO`'s
  `modified`, file sizes over 2 GiB, `JSON_PARSE`/`TO_NUMBER` integer text, TeeBox props — now reach
  a host as a `Long`, so a host that cast them to `Double` should read them as a `Number`.
  `TypeChecker.boxNumber` follows the new range.
- **Built-ins.** `MILTIME()` and `FILE_INFO`'s `modified` are integers (they were `Double`), and
  `FILE_INFO`/`LIST_DIR` sizes and the HTTP status are integers up to the range (they turned into
  `Double` past 32 bits). `JSON_PARSE`/`TO_NUMBER` read integer text inside the range as an integer.
- **Fixed: `RANDOM(min, max)` with a bound past 32 bits** returned 2147483647 every time — the bounds
  were cast to `int`. It now takes integer bounds anywhere in the range. A bound that is not one
  fails (`RANDOM() bounds must be integers within ±9,007,199,254,740,991`), where a fraction was cut
  toward zero (`RANDOM(1.2, 1.5)` gave `1`), and so does `min` greater than `max`
  (`RANDOM() min cannot be greater than max`, the JavaScript runtime's error), where it returned a
  number outside the bounds.
- **Fixed: `SUBSTRING` and `SLICE` positions past 32 bits** — `SUBSTRING("abcdef", 2, 3000000000)`
  returned `""`: the position was cast to `int` and the sum wrapped around. Positions now clamp on
  the `double`.
- **Fixed: a sleep past about 9.2e12 ms woke at once.** `SLEEP(ms)` and a `monitor` interval computed
  their wake time as `now + ms * 1_000_000` nanoseconds, which wrapped around into the past — a
  decimal `SLEEP` argument could do it before, and now so can a `monitor` literal, so a monitor
  ticked in a busy loop. `Scheduler.wakeAt` saturates the wake time instead.
- Tests: fixtures `107`–`110`, `115`, `77`, `114`, `136`, `146`, `147` and `152` moved to the new
  edges, new `157_integer_range_builtins`; `InterpreterTest.integerOverflowCoversAllOperators`,
  `dataConversionStillPromotesBeyondTheIntegerRange` and the new `hostLongsAreIntegersInsideTheRange`;
  `ListDirTest.sizesAndTimesPast32BitsAreIntegers`; `FacadeTest.rawBuiltinLongsGetTheirIntegerBox`;
  `CoopRuntimeTest.aLongSleepWakesNoEarlierThanItShould`;
  `BuiltinsTest` (`TO_NUMBER`, `JSON_PARSE`, `RANDOM`, `MILTIME`, `TRUNC`). 9,000 random integer
  expressions near the edges gave the JavaScript runtime's bytes. 154 fixtures; core 493 + CLI 52
  tests green.

## 0.41.0

**Spec v0.32.0 — JSON has no Infinity or NaN** (a review of TeeBox 1.40.0 found that a run returning
`CEIL(TO_NUMBER("1.7976931348623157e308"), -308)`, which is Infinity, could not be saved; the
language had the same gap).

- **`JSON_FORMAT`, `WRITE_JSON_FILE` and a non-string HTTP request body fail on Infinity, -Infinity
  and NaN** (mildly breaking). This runtime wrote the tokens `Infinity`/`-Infinity`/`NaN`, which no
  JSON reader accepts — `READ_JSON_FILE` could not read back what `WRITE_JSON_FILE` had written —
  and the JavaScript runtime wrote `null`. Now the error names the first such number, in the order
  the JSON is written, and the path a script reaches it by:
  `JSON_FORMAT() value.rows.2.rate is Infinity, which JSON cannot represent` (`body` instead of
  `value` for an HTTP body; positions 1-based; a key that is not a plain ASCII name quoted as JSON
  writes a string). The value is checked before anything happens, so `WRITE_JSON_FILE` writes
  nothing and the request is not sent. Display is unchanged.
- **Host API.** `TeeFormat.json` (and `TypeChecker.jsonStringify`) throws the new
  `TeeFormat.NotJsonException` instead of writing such a number; the new
  `TeeFormat.firstNonFinite(value, name)` returns the first one as `NonFinite(path, number)`, or
  null. It does not walk a `FILE_LINES` array that is still unread, whose lines are strings, so
  the file is not read again; one the script has changed is already read and is walked.
- **CLI.** `--result-only` reports a result holding such a number on stderr —
  `propertee2: the result contains NaN at result.list.2, which JSON cannot represent` — with exit
  code 1, as for a runtime error, instead of printing text that is not JSON.
- The `TeeFormat.formatDouble` comment no longer calls NaN unreachable: `Infinity - Infinity` makes
  it.
- Tests: new `155_error_json_nonfinite` and `156_error_write_json_nonfinite` (host-injected
  `testDir`; the file keeps its content, the value is checked before a missing directory, and a
  `FILE_LINES` array the script changed is checked like any other);
  `BuiltinsTest.jsonFormatRejectsNonFinite`, `TeeFormatTest.jsonHasNoNonFiniteNumbers` and
  `firstNonFiniteNamesThePath`, `FacadeHttpBuiltinTest.bodyJsonCannotHoldIsARuntimeErrorAndNothingIsSent`
  (no request reaches the server), `CliTest.resultOnlyRejectsANumberJsonCannotHold`. 153 fixtures;
  core 487 + CLI 52 tests green.

## 0.40.0

**Spec v0.31.0 — number patterns, `TEXT`, and `ALIGN_LEFT`/`ALIGN_RIGHT`/`ALIGN_CENTER`** (user
feedback: the Python-style `{:spec}` of 0.39.0 is hard for people who are not programmers to read,
which goes against what ProperTee is for).

- **Number patterns replace `{:spec}`** (breaking): a `FORMAT`/`PRINTF` placeholder is `{}` or
  `{pattern}`, a spreadsheet-style number pattern — `0` a digit always written, `#` one written only
  when there is one, `.`, a `,` in the integer part for groups of three, a final `%` for times
  100. `Builtins.NumberPattern` parses it in one linear scan (integer part `#`s then `0`s, a comma
  only between two of them; decimals `0`s then `#`s) — not with a regex, since `java.util.regex`
  recursed once per repeated symbol and a pattern of a few thousand symbols overflowed the stack;
  `Builtins.shape` writes the number with
  `value/DecimalDigits`: the new `scaled(2)` moves the point for `%` (so 0.145 is 15%, not the
  binary 14.499…%), then `round(decimals, HALF_UP)` and `fixed`, zero-filling the integer digits to
  the pattern's `0`s after the sign, grouping them, and dropping trailing zeros down to the
  pattern's `0` decimals. The integer digits are never cut and at least one is written; a value
  rounded to zero has no sign; Infinity and NaN are written as PRINT shows them. Every v0.30.0
  spec is now `invalid format: {:.2f}`, so nothing changes silently.
- **`TEXT(n, pattern)`** (catalog): one number under a pattern — the text `{pattern}` writes. The
  pattern is checked before the value: `TEXT() requires a string pattern`,
  `TEXT() invalid pattern: '0.0.0'`, then `TEXT() requires a number, got string`; a third argument
  is `TEXT() takes at most 2 arguments`.
- **`ALIGN_LEFT`, `ALIGN_RIGHT`, `ALIGN_CENTER(value, width)`** (catalog): the value as PRINT shows
  it, padded with spaces to `width` screen columns; longer text is not cut, and centering puts the
  odd space on the right. `width` is a whole number from 0 to 999
  (`ALIGN_LEFT() width must be an integer from 0 to 999`); a third argument is an error, kept free
  for a fill character. The new `value/DisplayWidth` counts columns per code point from two frozen
  Unicode 16.0 tables: 0 for General_Category Mn/Me/Cf and the Hangul medial/final jamo
  (U+1160–U+11FF, U+D7B0–U+D7FF), 2 for East_Asian_Width W/F and the CJK blocks and planes whose
  unassigned code points default to W, 1 otherwise. The JavaScript runtime holds the same tables.
- Tests: `148_format`, `149_printf`, `150_error_format` rewritten for patterns; new `152_text`
  (a 4,096-symbol pattern included), `153_align` (the zero-column rule before the wide one, an
  unpaired surrogate) and `154_error_text_align`; `BuiltinsTest` (`format`, `text`, `align`),
  `DecimalDigitsTest.scaledMovesOnlyThePoint` and the new `DisplayWidthTest`. Every string of up to
  seven symbols over `0 # , . % x` (335,922) is accepted or rejected exactly as the pattern regex
  says, in this runtime and the JavaScript one; 16,000 random pattern cases matched a Python
  `decimal` model and the JavaScript runtime, and every table edge (±1) plus 3,000 random code
  points (5,150 in all) matched Python `unicodedata` and the JavaScript runtime. 151 fixtures;
  core 479 + CLI 51 tests green.

## 0.39.0

**Spec v0.30.0 — rounding to digits, `TRUNC`, and formatted output** (user request: there was no way
to keep a number of decimal places — 3.48 → 3.4 —, with every rounding direction and a way to print
with a format).

- **`ROUND`, `FLOOR`, `CEIL(n, [digits])` and the new `TRUNC(n, [digits])`.** Without `digits` they
  return an Integer as before (overflow-checked through `intResult`). With `digits` they return a
  Double: `value/DecimalDigits` takes the shortest digits from `Double.toString` — the digits
  `TeeFormat` displays, now shared with it — rounds that digit string at the place (`HALF_UP`,
  `FLOOR`, `CEILING`, `DOWN`) and reads the result back with `Double.parseDouble`. So
  `FLOOR(0.29, 2)` is 0.29 (the binary value is 0.28999…), places beyond the digits change
  nothing, a unit above the number leaves 0 or one unit, a result past the double range is
  Infinity, and Infinity/NaN come back as is. `digits` must be a whole number
  (`ROUND() digits must be an integer`); a third argument is `ROUND() takes at most 2 arguments`
  instead of being dropped.
- **`ROUND` sends a tie away from zero** (breaking): `ROUND(-2.5)` is -3, where `Math.round` gave
  -2. The no-digits path tests `|n| - floor(|n|) >= 0.5`, which is exact.
- **`FORMAT(format, values...)`** (catalog) and **`PRINTF(format, values...)`** (interpreter-
  dispatched beside `PRINT`, writing one line to the same output sink) share `Builtins.format`:
  `{}`, `{:[<>^][0][width][,][.Nf]}`, `{{`/`}}`; width and precision of at most three digits; `0`
  combines with neither an alignment nor `,`. `.Nf` rounds the shown digits half away from zero and
  never uses an exponent; a value rounded to zero has no sign. The format is checked whole first —
  `invalid format: {:x}`, `unclosed {`, `unmatched }` —, then the count
  (`format has 2 placeholders, got 3 values`), then number-only specs
  (`{:.2f} requires a number, got string`); PRINTF's errors carry its name and no position.
- **Host API:** `PRINTF` joins `Engine.INTERPRETER_DISPATCHED_NAMES`, so registering an external
  under it is an `IllegalArgumentException`; `BuiltinFunctions.knownFunctionNames()` lists it, and
  `TRUNC`/`FORMAT` come from the catalog. `setIgnoredFunctions` blocks names one by one, so a host
  that ignores `PRINT` to silence scripts must ignore `PRINTF` too (TeeBox ignores none).
- Tests: `145_round_digits`, `146_round_ties`, `147_error_round_args`, `148_format`, `149_printf`,
  `150_error_format`, `151_error_math_args` (the math built-ins' argument errors, which the
  JavaScript runtime now matches); `BuiltinsTest` and the new `DecimalDigitsTest` pin the digits,
  directions, types and messages. A 16,000-case comparison against Python `decimal` on `repr`
  digits and the JavaScript runtime agreed except at `5e-324`, whose shortest digits are
  implementation-defined. 148 fixtures; core 468 + CLI 51 tests green.

## 0.38.0

**Spec v0.29.0 — regular-expression matches as objects, and `REGEX_FIND_ALL`** (user request:
`REGEX_FIND`'s `[fullMatch, group1, …]` put group 1 at `.2` in a language that counts from 1, gave
only the first match, and dropped the names of named groups).

- **`REGEX_FIND` returns a match object** `{match, position, groups, named}` instead of an array.
  `position` is `Matcher.start() + 1` (UTF-16 units, like `FIND`), `groups.N` is group N, and
  `named` holds the named groups by name in pattern order (`Matcher.namedGroups()` sorted by group
  number). A group that took no part in the match is `{}`, and no match is still `{}`. Breaking:
  a v0.28.0 index access such as `res.2` now fails with `Property '2' does not exist`.
- **`REGEX_FIND_ALL(s, pattern)`** (new) returns every match as such an object by repeating
  `Matcher.find()`: left to right, without overlap, one position further after an empty match;
  `[]` when there is none.
- Tests: fixture `81_string_matching` reads the new fields (its output is unchanged);
  `141_regex_find_object` (the fields, named groups, a group that took no part, empty-match
  positions), `142_regex_find_all` (several matches, no overlap unlike `FIND`, empty matches, `^`),
  `143_error_regex_find_old_index` (the old `res.2` fails loudly) and
  `144_error_regex_invalid_pattern` (the message names the pattern). `BuiltinsTest` pins the field
  and name order and the regex messages. 141 fixtures; core 448 + CLI 51 tests green.

## 0.37.0

**Spec v0.28.0 — `LIST_DIR_NAMES` gives each entry's type** (user feedback on 0.36.0:
`LIST_DIR_NAMES` was fast, but without a type it could not stand in for `LIST_DIR`).

- **`LIST_DIR_NAMES` returns `{name, type}` objects** instead of name strings.
  `host/DirListing.names` reads each entry once with a `NOFOLLOW_LINKS` `readAttributes` (an
  `lstat`): a symbolic link is `"link"` whatever it points to, a directory `"dir"`, anything else
  `"file"`. An entry gone since the directory was read is left out; any other failure — a
  directory with read but not execute permission — fails the call, as it does for `LIST_DIR`.
  What links point to is still never read. 20,000 links on a local SSD, warm cache: names alone
  15 ms, names and types 60 ms, `LIST_DIR` 97 ms; the gap to `LIST_DIR` widens where the links
  point into another (network) file system.
- **Host API (breaking for overriders).** `listDirNames(path, pattern)` on both
  `PlatformProvider` interfaces returns entries — `List<DirEntry>` / `List<FileEntry>`, `size`
  unused — instead of `List<String>`. Its default returns `listDir(path, pattern)` as is, so a
  provider that only lists gives the types of its own listing (links followed there). The default
  providers and `PlatformAdapter` follow; a provider that overrode the 0.36.0 `List<String>`
  signature no longer compiles.
- Tests: fixture `140_list_dir_pattern` prints each entry's name and type and keeps its pattern
  checks on the names; `interp/ListDirTest` pins that every link is `"link"` (to a file, to a
  directory, broken, looping), that a directory whose entries cannot be examined fails both
  listings, and the default for a provider that implements only `listDir(path)`. 137 fixtures;
  core 439 + CLI 51 tests green.

## 0.36.0

**Spec v0.27.0 — `LIST_DIR`: links that cannot be followed, name patterns, names only** (user
report: on the CLI, `LIST_DIR(".")` over a directory of links failed as a whole with only
`'./VSQ14K2XR.99'` as its message — one link pointed at a file that no longer existed — and a
directory of many links listed slowly even when it worked).

- **A link that cannot be followed is listed, not fatal.** `host/DirListing` reads each entry once
  with `Files.readAttributes` (following links; the old code stat'ed twice, `isDirectory` then
  `size`), and when that fails a `NOFOLLOW_LINKS` read decides: a symbolic link becomes
  `{type: "link", size: 0}`; an entry gone since the directory was read is left out; anything else
  still fails the call. Links that resolve are listed as before, as the file or directory they
  point to.
- **`LIST_DIR(path, pattern)`**: an optional glob over entry names, applied by
  `Files.newDirectoryStream(dir, glob)` — Java's `getPathMatcher("glob:...")` syntax (`*` also
  matches a leading dot, `[!...]` negates, `{a,b}`, `\` escapes; case-insensitive only on
  Windows). `Builtins.patternProblem` turns an empty pattern, one containing `/` (names never
  match it) and a malformed one into an error Result before any provider is called; a non-string
  pattern is the usual `LIST_DIR() requires a string argument` runtime error.
- **`LIST_DIR_NAMES(path, [pattern])`** (catalog, host-gated): the sorted names alone from the
  directory stream, with no per-entry stat, so it never touches what links point to.
- **File error messages name the reason.** NIO's `NoSuchFileException`/`AccessDeniedException`/
  `NotDirectoryException` carry only the path, which `ioResult` passed through as the whole
  message. `host/FileErrors.message` now prefixes the reason (`No such file or directory: ./x`,
  `Permission denied: ...`, `Not a directory: ...`) for every Result-returning file builtin on the
  default provider.
- **TeeBox lists the same way.** The v1 façade's `platform.DefaultPlatformProvider` (which
  TeeBox extends) now lists through `DirListing` too. Before, it used `java.io.File`, which listed
  a link that cannot be followed as an empty `"file"`, gave a directory its on-disk size (64,
  4096, ...) instead of 0, listed an unreadable directory as empty, and reported a missing path as
  `Not a directory`.
- **Host API.** Both `PlatformProvider` interfaces gain default methods
  `listDir(path, pattern)` (filters the provider's own `listDir(path)`) and
  `listDirNames(path, pattern)` (names from `listDir(path, pattern)`); the default providers
  override them, and `PlatformAdapter` forwards them to the v1 provider. `LIST_DIR` without a
  pattern still calls the one-argument `listDir`, so a provider that restricts paths there keeps
  doing so; one that restricts paths overrides the new methods too, as for `readAt`.
- Tests: fixture `140_list_dir_pattern` (testDir-injected) pins the glob rules, sorting, and the
  pattern error Results; `interp/ListDirTest` covers links (to a file, to a directory, broken,
  looping, to an unreadable target), an unreadable directory, the reason-first messages, the same
  output through the v1 façade, and a pre-0.36.0 provider that implements only `listDir(path)`.
  137 fixtures; core 438 + CLI 51 tests green.

## 0.35.0

**Spec v0.26.0 — `FILE_LINES`: a file as an array, read as it is used** (user report: going
through a large file with `READ_LINES` windows is awkward for non-programmers and quadratic —
every window re-reads the file from the start, 19.6 s for a million lines. The design discussion
rejected a file handle (nothing closes it; a shared mutable position breaks value semantics and
worker purity), an offset cursor (chunk-and-inner-loop is hard for the audience) and a loop-only
form (a call that is legal in one expression position and not another), and settled on an array
that reads itself lazily).

- **`FILE_LINES(path)`** (catalog, host-gated like the other file builtins) returns a
  `value/LazyLines`: to a script an ordinary array — `TYPE_OF` `"array"`, `LEN`, indexing,
  `SLICE`, `==`, display, JSON, loops, copies — that holds only the path and the file's identity
  at the call and reads the file when used. A `loop` over an unread one streams it
  (`Interpreter.streamLoop`, 64 KB chunks through `value/LineReader`, only the current line
  kept); `LEN` counts without keeping; a copy shares the recipe; anything else loads the lines into
  a plain list first, refused above the whole-use limit (64 MB) with `FILE_LINES() 'x' is too large
  to use as a whole (494 MB, the limit is 64 MB) — go through it with a loop: loop line in ... do`.
  A million lines stream in 0.65 s (the window idiom took 19.6 s); ten million lines (495 MB)
  run in a 32 MB heap in 4.5 s.
- The array is the file as it was at the call: appended bytes are not part of it (a live log can
  be read; appending to the file being looped over does not prolong the loop), and a file
  truncated, rewritten — by this run (`WRITE_FILE`/`WRITE_LINES`/`WRITE_JSON_FILE`/`DELETE_FILE`
  are counted per path in `Builtins.noteRewrite`, since a same-size rewrite in the same
  millisecond leaves no other trace) or by anyone else — or deleted since fails the next read with
  `FILE_LINES() cannot read 'x': it was modified after FILE_LINES() was called — call FILE_LINES()
  again` (`truncated` / `rewritten` / `deleted` when the runtime can tell). The check compares
  size, modification time and a CRC32C of the first and last 4 KB, before every chunk and after
  the last.
- Not a Result: a missing file, a directory or an unreadable file is a runtime error at the call
  (`FILE_LINES() cannot read 'x': no such file`); invalid UTF-8 and a line over the line limit
  (16 MB) fail when reached, so a loop has processed the lines before. Lines end at `\n`,
  `\r\n` or `\r`; a leading UTF-8 BOM is dropped (`READ_LINES` keeps it). The loop-iteration cap
  applies as to any array. Loop-raised read errors carry the loop's position; through a builtin
  (`LEN`, an index) they are positionless as every catalog error is.
- Concurrency (reviewed against `multi` before the design was accepted): no file stays open
  between chunks, so a loop suspended at a statement switch, a `SLEEP` or a debugger pause holds
  no descriptor — 600 workers streaming at once fit a 256-descriptor limit; every read goes
  through `Interpreter.ioGate`, which releases the baton (`Coop.blocking`) on a running fiber
  outside a debugger pause and reads in place otherwise (a host thread, code already off the
  baton inside a gated builtin, the all-stop pause), so a worker's `LEN` over ten million lines
  no longer freezes the monitor (worst tick gap 59 ms at a 50 ms interval; 700 ms when the load
  held the baton); a snapshot value shared by workers is loaded once under its own monitor, which
  is only ever taken off the baton; `LineReader` buffers are sized to the file.
- Host boundaries get plain values: the top-level `return` value, `Engine.Outcome.result()`,
  the arguments of host external functions, and `TypeChecker.deepCopy` (the v1 façade's copy
  that TeeBox uses for run results) read a `FILE_LINES` array in full (`Values.materialize`) — a
  too-large one fails there with the whole-use error, inside the run for `return`.
  `Engine.setFileLinesLimits(loadLimitBytes, maxLineBytes)` and the façade's
  `setFileLinesLimits` configure the limits per run.
- `PlatformProvider.readAt(path, offset, buf, len)` — on the host interface and, for façade hosts
  like TeeBox, the v1 one (both default to direct file access, `PlatformAdapter` delegates) — is
  the chunk seam, so a provider that virtualizes or restricts files covers `FILE_LINES` too;
  `fileExists`/`fileInfo` supply the identity.

Fixtures 138_file_lines (host-injected `testDir`, like 85) and 139_error_file_lines_missing;
`interp/FileLinesTest` covers the change detection, the limits, the BOM, the host boundaries,
twenty workers sharing one value and the loop cap. `docs/LANGUAGE.md` synced with the spec
(runtime note on the gate and the boundaries). **136 conformance fixtures / 481 tests green (both
modules); dist rebuilt. TeeBox is unaffected until it picks the engine up (its lint enumerates
the catalog, so `FILE_LINES` is known to it automatically).**

## 0.34.0

**`:load` only loads, and `--result-only` prints a script's result** (host/CLI only, zero
language/spec change — the same release class as 0.31.0).

`:load` (user report: it ran the script at once, although `:run` and `:debug` exist for that):

- `:load <file>` reads the script, checks its syntax, and makes it the default target of
  `:run`/`:debug`/`:list`, printing `loaded <file> — :run runs it, :debug pauses at its first
  statement`. It no longer runs the script — no output, no globals or functions in the session —
  so the script can be listed and given breakpoints (`:b <line>`) before its first run. A syntax
  error is reported right away; the target still switches to the file, so after a fix in the
  editor `:run` alone picks it up.
- `:run`, `:debug`, and `:list` are unchanged, and `propertee2 -i script.tee` still runs the
  script before the first prompt (like `python -i`) and makes it the `:run` target.
- `:load` now matches only as a whole command (`:loadx` is no longer read as `:load x`), like
  `:run`/`:debug`/`:list`. `:help` describes the load/run split; the shared read-and-check step is
  `Repl.readAndParse`, and the run path is `Repl.runFile` (was `load`).

`--result-only` (user request: a script ending in `return true` printed nothing in script mode —
the top-level `return` is the host's result channel, kept apart from stdout since v1):

- `propertee2 --result-only script.tee` discards the script's `PRINT` output and writes only its
  result to stdout, as one line of JSON (`TeeFormat.json`, the `JSON_FORMAT` form). The result is
  the value TeeBox reports for a run: the top-level `return` value, else the final `result` global,
  else `{}`. Runtime diagnostics on stderr (`[THREAD ERROR]`, `[MONITOR ERROR]`, loop warnings)
  are kept. A runtime error leaves no result, so its `Runtime error:` line goes to stderr and the
  exit code is 1; the default mode keeps the conformance contract (error on stdout, exit 0).
- The option must precede the script path (later words are `_ARGS`); combining it with `-i`, or
  using it without a script, is a usage error (exit 2).
- Host API: `Engine.execute(...)` runs exactly like the live-sink `run(...)` overloads (which
  now delegate to it) and returns an `Engine.Outcome` — `hasExplicitReturn`, `returnValue`, the
  final globals, and `result()` with the resolution above. Script mode in `Main` now returns its
  exit code from `Main.run(...)` instead of calling `System.exit` inside, so tests can drive it.

**134 conformance fixtures / 471 tests green (both modules); dist rebuilt + smoke-tested. The
JavaScript runtime and TeeBox are unaffected (js has no `:load` or `--result-only`; TeeBox embeds
only propertee-core, whose change is additive).**

## 0.33.0

**Spec v0.25.0 — `TO_NUMBER` reads exactly a decimal numeral** (the `TO_NUMBER` divergence found
during 0.32.0: `TO_NUMBER("0x10")` was `16` in js but an error here, `TO_NUMBER("1f")` was `1` here
but an error in js). Mildly breaking, no grammar change; PURE catalog
(`Builtins.registerTypeAndString`):

- `toNumber` strips the six spec whitespace characters with the `trimWhitespace` helper `TRIM`
  uses, then matches the text against `DECIMAL_NUMERAL` — an optional sign, ASCII digits with an
  optional fraction (`.5` and `5.` included), an optional exponent — before any parser sees it.
  `Double.valueOf` used to read the type suffixes `f`/`F`/`d`/`D` (`"1f"` → `1`), hexadecimal
  floating point (`"0x1p3"` → `8`), `"NaN"`, and `"Infinity"`, and `Integer.valueOf` read
  non-ASCII digits (`"１２"` → `12`); `String.trim()` also dropped the other C0 controls. All of
  these are runtime errors now.
- Digits-only text that fits 32 bits is still an `Integer` and every other numeral a `Double`
  (spec v0.13.0/v0.14.0, as in `JsonParser.number`). A numeral too large for a double (`"1e999"`)
  is `TO_NUMBER() value out of range: '1e999'` instead of `Infinity`, which `JSON_FORMAT` wrote as
  the invalid JSON token `Infinity`.
- The conversion error is `TO_NUMBER() cannot convert 'x' to number` (was
  `Cannot convert 'x' to number`), quoting the argument as given; the js runtime uses the same
  text.

Fixtures 136 (`136_to_number_numerals` — numerals, then the rejected forms caught as worker error
Results) and 137 (`137_error_to_number_hex`), byte-identical with the JavaScript runtime. The
non-ASCII cases stay out of the ASCII `.expected` files and are covered by
`BuiltinsTest.toNumberNumerals` (and the same list in propertee-js `test/run_to_number_test.js`).
No new built-in, so TeeBox needs only the usual engine pickup and editor-asset refresh (inlined
bundle, `TO_NUMBER` reference entry).

**134 conformance fixtures / 460 tests green (both modules), 5× deterministic; dist rebuilt +
smoke-tested.**

## 0.32.0

**Spec v0.24.0 — `WORDS`, a pinned whitespace set, and no empty `SPLIT` delimiter** (user report:
`SPLIT("    test 1  2", " ")` returned `[ '', '', '', '', 'test', '1', '', '2' ]` where the words
`[ 'test', '1', '2' ]` were wanted). Mildly breaking, no grammar change; all three live in the
PURE catalog (`Builtins.registerTypeAndString`):

- `WORDS(s)` — new: the maximal runs of non-whitespace, in order, so never an empty string; empty
  or all-whitespace input → `[]`. `SPLIT` keeps its lossless contract (every field kept, so
  `JOIN(SPLIT(s, d), d) == s`).
- `TRIM` strips exactly the six spec whitespace characters (space, `\t`, `\n`, VT, `\f`, `\r`)
  through the `isWhitespace` helper that `WORDS` shares. `String.trim()` also stripped the other
  C0 controls (U+0000–U+0008, U+000E–U+001F), which the JavaScript runtime kept; `TRIM` now keeps
  them here too. `TO_NUMBER`'s surrounding-whitespace tolerance is untouched.
- `SPLIT(s, "")` is a runtime error (`SPLIT() requires a non-empty delimiter`, positionless
  catalog form). It used to return the characters plus a trailing `""` here but only the
  characters in js; `CHARS` is the way to split into characters.

Fixtures 134 (`134_words_whitespace`) and 135 (`135_error_split_empty_delimiter`), byte-identical
with the JavaScript runtime. Hosts pick `WORDS` up through `knownFunctionNames` (0.13.0), so
TeeBox's server lint needs no change; its static editor assets (inlined browser bundle,
highlighter list, reference panel) need the usual refresh.

**132 conformance fixtures / 455 tests green (both modules), 5× deterministic; dist rebuilt +
smoke-tested.**

## 0.31.0

**REPL re-execution commands** (host/CLI only, zero language/spec change — the same release class
as 0.18.0's REPL and 0.29.0; user request "REPL에서 로드된 스크립트를 다시 실행/디버깅").

- `:run [file]` re-executes a script in the session (defaulting to the last loaded/run one);
  `:debug [file]` restarts it paused before the first statement — a restart under the debugger
  without editing a `debug` statement in. `:list [file]` prints a script with 1-based line
  numbers, marking breakpoint lines with `*`, matching the numbers `:b` and the debugger use.
  An explicit path to `:run`/`:debug` becomes the new default target; `:list` only peeks.
- New engine hook `Engine.Session.eval(source, pauseAtEntry)` / `Interpreter.runSnippet(root,
  pauseAtEntry)`: a one-shot entry pause reusing the existing stepping machine (a `STEP` stop
  before the first root statement; ignored without a debug handler).
- Re-importing an alias already bound in a persistent session now re-resolves the same module id
  against its current stored content with fresh module globals (current-content semantics), so a
  re-run reflects edits to imported modules. A different module id under the same alias, or a new
  alias duplicating a still-bound identity, remains an error.

**130 conformance fixtures / 450 tests green (both modules), 5× deterministic; dist rebuilt +
smoke-tested. The JavaScript playground REPL and TeeBox are unaffected (js has no `:load`-style
REPL; TeeBox builds a fresh interpreter per run).**

## 0.30.0

**Spec v0.23.0 — depth-one imports and function-only modules.**

- Added `import util.file as file` / exact `import util.file.2 as file_v2` and qualified
  `file::function(...)` calls. Imported top-level code is skipped; only direct root functions are
  registered. Module globals are private, per-run, initially empty, and initialized explicitly.
- Added the host `ModuleResolver` contract. CLI resolution uses the entry directory (or
  `--module-root`), selects the greatest numeric `file.N.tee`, falls back to `file.tee` only when
  no numeric version exists, and rejects real paths outside the root.
- All direct imports resolve, parse, and validate before entry side effects. Nested imports,
  duplicate aliases, and duplicate resolved identities fail the load. Arguments and returns are
  deep-copied across the boundary.
- `multi` snapshots entry and module globals together. Imported functions run in workers against
  the module snapshot under existing purity rules. Debug stops, call sites, and module-specific
  breakpoint sets carry source identity; monitor execution remains excluded.
- The v1 compatibility façade exposes the module resolver and source-specific breakpoint sets for
  TeeBox. The Java 7/8 `propertee-java` implementation remains unchanged.
- Shared fixture 133 now pins latest/exact resolution, skipped module top-level code, state,
  deep-copy boundaries, and worker snapshots in both Java and JavaScript. Entry import-load errors
  retain the path-free compatibility format; qualified calls perform one return-boundary copy.

**130 conformance fixtures / 440 Java tests green; import behavior is covered by core and CLI
host-resolver tests.**

## 0.29.0

**Auto-display of function return values while stepping** (host API only, zero language/spec
change — the same release class as 0.13.0/0.26.0; user request "디버깅 중 함수의 반환값을 자동으로
표시할 수 있도록 API 추가").

- `DebugFrame.returns()` → `List<DebugReturn>` (`function` + deep-copied `value`): the
  user-function returns the step that produced this STEP stop crossed, chronological. Recorded
  are only normal returns on the stepping logical thread that land in the frame the step was
  armed in or shallower — the calls made from the stepped statement itself (stepOver/stepInto)
  or the function stepOut left, never their nested/recursive inner calls, so the list stays
  small and relevant (GDB `finish` / VS Code step-out semantics). Error unwinding records
  nothing; DEBUG_STATEMENT/BREAKPOINT stops deliver an empty list (the all-stop rule extends to
  crossed returns: a breakpoint hit drops them); `eval` from a break never records.
- CLI REPL `debug>`: a step stop first echoes `f returned <value>` per crossed return.
- DAP: the Locals scope leads with VS Code-style `(return) f` pseudo-variables right after a
  step; Globals stay plain. The VS Code extension needs no change.
- The v1 façade inherits the API automatically (`DebugFrame` is shared); a façade host like
  TeeBox reads `frame.returns()` in its handler with no new wiring.

**129 conformance fixtures / 425 tests green (both modules), 5× deterministic; dist rebuilt +
smoke-tested.**

## 0.28.0

**Spec v0.22.0 — debug inside `multi` workers; monitor remains excluded.** No grammar change and
no normal-run behavior change: without a debug handler, `debug` is still a no-op everywhere.

- Explicit `debug` statements and line breakpoints now stop in worker functions as well as the
  main logical thread. `DebugFrame.threadId()` / `threadName()` identify the paused worker while
  preserving its locals, read-only global snapshot, and call stack.
- `stepInto` / `stepOver` / `stepOut` are scoped to the logical thread that armed the step, so a
  ready sibling cannot steal the next step stop. An explicit `debug` or breakpoint may still stop
  any worker, as expected.
- Monitor iterations deliberately never stop or emit debug callbacks. A worker-side
  `DebugFrame.quit()` aborts the whole run promptly but only aborts the current Scheduler, so an
  `Engine.Session` remains reusable just like a main-thread debugger quit.
- DAP maps core main id 0 to thread 1 and a paused worker id N to DAP thread N+1; the REPL prompt
  also prints worker identity. The JavaScript scheduler exposes matching worker identity/reason
  metadata and worker-scoped stepping; its synchronous monitor execution remains uninstrumented.
- The v1 façade receives the same worker frames without API replacement. The frozen Java 7/8
  `propertee-java` runtime is intentionally unchanged.

**129 conformance fixtures / 416 Java tests green (both modules), 5× deterministic; 120
JavaScript fixtures + 4 host-API tests green; TeeBox suite green unchanged.**

## 0.27.0

**Spec v0.21.0 — monitor thread information and default one-line SHELL progress.** This is mildly
breaking only for scripts that read a thread Result's `value` inside a `monitor`; grammar and the
post-`multi` result collection are unchanged.

- Each monitor capture keeps genuine Result identity and `status`/`ok`, but projects the copied
  `value` to `{id, key, functionName, state, returnValue, shell}`. `returnValue` holds the ordinary
  worker value. The live collection is never mutated, so after `multi ... end` the ordinary value
  is assigned exactly as before.
- `shell` is one replace-on-next-call slot for the worker's current or latest SHELL, not a command
  history. It exposes portable state plus host-provided task id, PID, exit code, elapsed time,
  final Result, and a default one-line output tail. `output` is blank with `updated=false` when the
  bounded capture did not change. No `tail` grammar was added and no separate watcher thread is
  created; the already-blocking SHELL worker polls its host task with bounded waits.
- `SimpleTaskRunner` now evicts the oldest bytes after its per-stream 1 MiB cap and retains the
  newest suffix, instead of discarding all later output. Complete large stdout remains an explicit
  redirection/file responsibility.
- TaskRunner remains source/binary compatible. Existing TeeBox runners supply the richer metadata
  through their existing API; its full test suite passes unchanged. The JavaScript runtime mirrors
  the monitor projection (its standard SHELL remains a process-less stub), and browser/docs bundles
  were regenerated. The frozen Java 7/8 `propertee-java` runtime is intentionally unchanged.
- The observation seam only routes to the original TaskRunner-backed SHELL: re-registering the
  name (`Interpreter.addRawBuiltin`) retires the seam, so a replacement runs unobserved and the
  monitor's `shell` projection stays `{}` (host-registered external SHELLs never had the seam).

Fixture 132 pins the portable monitor contract. **129 conformance fixtures / 410 tests green
(both modules), 5× deterministic; 120 JavaScript fixtures + 3 host-API tests green; TeeBox suite
green unchanged.**

## 0.26.0

**v1 façade debug hooks** (host API only, zero language change — the same release class as
0.13.0's `knownFunctionNames`; the prerequisite for TeeBox's failed-run debug re-run). The
0.22.0/0.23.0 debugger existed only on the core `Interpreter` and `Engine.Session`; a façade
host (TeeBox drives `ProperTeeInterpreter` + `scheduler.Scheduler`) had no way to reach it,
because the core interpreter is a local created inside `execute()`.

- `ProperTeeInterpreter.setDebugHandler(DebugHandler)` — arms `debug` statements, line
  breakpoints, and stepping on the façade run, with engine semantics unchanged (root logical
  thread in NORMAL context only; the handler runs on the paused fiber holding the baton, so all
  `DebugFrame` access belongs inside `onBreak` — a host serving remote debug clients relays
  commands to it via a queue, the `cli/Dap` Query/Resume pattern).
- `ProperTeeInterpreter.debugBreakpoints()` — a live concurrent set of 1-based lines owned by
  the façade; the per-run core interpreter **adopts this very set** (new core setter
  `Interpreter.setDebugBreakpoints`), so pre-run seeding and mid-run mutations from any thread
  both take effect.
- `DebugFrame.quit()` unwinds `execute()` with the raw `interp.DebugQuit` — deliberately NOT
  converted to `ProperTeeError`/`ProperTeeAborted`, so a host can record an operator-ended
  debug run distinctly from a script failure or a cancel. The main logical thread still reaches
  a terminal listener state (`FacadeDebugTest` pins all of the above).

**128 fixtures / 405 tests green, 5× deterministic; TeeBox suite green unchanged.**

## 0.25.0

**Spec v0.20.0 — `_ARGS`: positional invocation arguments** (user design request "CLI 파라메터를
스크립트에서 참조"; additive, non-breaking — no grammar change, `_ARGS` joins `_PROPS` as the
second reserved global).

- `_ARGS` is a **string array** of the positional arguments: on the CLI, everything after the
  script path (`propertee2 deploy.tee prod eu-west 42` — option parsing stops at the file, like
  python; the old "only one input file" error is gone). 1-based, iterable, and **always
  present** — the empty array when there are none. Elements stay strings; number entry is
  explicit (`TO_NUMBER`), consistent with nominal identity (v0.14.0).
- Deliberately **not** inside `_PROPS`: the documented iterate/dump patterns
  (`JSON_FORMAT(_PROPS)`, `loop k in KEYS(_PROPS)`) stay pure, and args don't collide with `-p`
  keys. A caller-supplied property literally named `_ARGS` wins — the same precedence rule as
  `_PROPS` (`ArgsTest` pins both).
- Wiring: `Engine.setArgs(List<String>)` (chainable; `Session` inherits it — the `-i` REPL and
  `:load` share the invocation's args), CLI script mode and REPL preload, and the DAP server's
  launch `args` — the VS Code launch-config field that existed since 0.5.0 now actually works
  (extension 0.6.1 documents it).
- Injection lives next to `_PROPS` in the interpreter (`builtinProps`), so scope behavior is
  identical: bare at top level, `::_ARGS` in functions/`multi` setup, worker/monitor snapshot
  reads.

Fixtures 130 (harness-injected; the .expected generated end-to-end through the real CLI with
real trailing args) and 131 (empty default). **128 fixtures / 400 tests green, 5×
deterministic.** Ecosystem: spec v0.20.0 (EN + ko + grammar copies), js synced (visitor
`setArgs` + `pt.js` trailing args + fixtures byte-identical, 122 passed), VS Code extension
0.6.1 (launch `args` description + README), v1 out of scope.

## 0.24.0

**`propertee2 --dap` — a Debug Adapter Protocol server on stdio** (host/CLI only, zero language
change; the piece that turns the VS Code extension's F5 into a real debugger with breakpoints,
stepping, stack, variables, and REPL/hover evaluation — closing the "VSIX real breakpoints"
deferral from 0.22.0/0.23.0).

- `cli/Dap`: framed DAP messages (Content-Length; parsed/serialized with the engine's own
  `JsonParser`/`TeeFormat.json` — no dependencies). Implements initialize/launch (with `props` →
  `-p`-style injection and `noDebug` = plain run)/setBreakpoints (live into
  `Session.debugBreakpoints()`, mid-run updates included)/configurationDone (start when both it
  and launch have arrived, order-independent)/threads/stackTrace/scopes (Locals + Globals)/
  variables (display form, flat)/evaluate (paused scope, hover + REPL)/continue/next/stepIn/
  stepOut/disconnect. Output and runtime errors arrive as `output` events; a script runtime
  error keeps the exit-0 CLI contract.
- Threading: the script runs on a daemon thread whose `DebugHandler` blocks on a command queue;
  since the paused frame is fiber-confined (ScopedValue), every frame access is shipped to that
  thread as a query and answered via a future. `stopped` reasons: breakpoint (with "debug
  statement" description for `debug`), step.
- Deliberate limits, documented: one thread ("main"), flat variables, optimistic breakpoint
  verification (a line with no statement never fires), no `pause` request (disconnect ends the
  process). Worker/monitor debugging remains out of scope.
- `DapTest` drives full sessions over in-memory pipes — the exact VS Code wire: breakpoint hit →
  stack/variables/evaluate → continue; `debug` statement stop → step; `noDebug`; runtime-error
  contract. (The test pipe is hand-rolled: `java.io.Piped*Stream` kills the stream when the
  writing *thread* dies, and the server legitimately writes from two.)

VS Code extension 0.6.0 (ProperTee repo) switches to this server as a `DebugAdapterExecutable`
— see its README; it requires runtime 0.24.0+.

**126 fixtures / 390 tests green, 5× deterministic.**

## 0.23.0

**Debugger phase 2 — stepping, call stack, line breakpoints** (host/CLI only, zero language
change; completes the pdb feature set on 0.22.0's hook).

Engine:

- A pre-statement hook (`Interpreter.debugStep`, called from `exec` — a single null check when
  no handler is attached, so conformance behavior and cost are untouched) drives two new break
  reasons alongside the `debug` statement: **STEP** and **BREAKPOINT** (`DebugFrame.reason()`).
- `DebugFrame.stepInto()/stepOver()/stepOut()` — pdb's step/next/return, with call depth =
  the local-frame stack size; any break disarms the pending step (one pause per statement, and
  stepping onto a `debug` statement yields that break only). A step armed when a run ends does
  not leak into the next snippet (reset per run).
- `DebugFrame.callStack()` → `DebugCallSite(function, line, column)` list, outermost first —
  maintained per-fiber (in `ExecContext`) only while a handler is attached, push/pop balanced
  by a captured gate.
- `DebugFrame.statementText()` — the paused statement's source (first line + " …" for blocks),
  sliced from the ANTLR char stream, so hosts can show *what* is about to run.
- `Interpreter.debugBreakpoints()` / `Engine.Session.debugBreakpoints()` — a live mutable set
  of 1-based lines (per-snippet/loaded-file numbering) that break before executing; fires every
  time the line runs (loop iterations included). Only consulted on the root logical thread in
  NORMAL context.

CLI (`debug>` prompt): `:n`/`:next`, `:s`/`:step`, `:r`/`:return`, `:w`/`:where` (call chain +
current statement), `:b [line]` / `:bd [line]` — breakpoints are also settable at the `pt>`
prompt before a `:load`. Step and breakpoint stops show the statement about to run
(`at line 7:0: b = inner(a)`); the `debug`-statement banner is unchanged from 0.22.0.

Deferred still: worker/monitor debugging, and real breakpoints in the VS Code extension (needs
an adapter↔runtime protocol; the engine hook is now sufficient for it).

`DebugHandlerTest` +5 (step over/into/out with call-stack assertions, per-iteration breakpoint,
statement-text slicing, no step leak across runs) and `ReplTest` +4 piped walks.
**126 fixtures / 386 tests green, 5× deterministic.**

## 0.22.0

**pdb-style interactive debugger — `DebugHandler` host API + REPL `debug>` prompt, `:load`,
`-i`** (user request "REPL로 파이썬과 같은 디버깅"; host/CLI only, zero language change — the
spec already defines `debug` as "pauses in a debug mode, no-op in normal execution", so this is
another debug-mode host, the same release class as 0.18.0's REPL. 126 fixtures byte-identical;
fixture 70's no-op contract untouched).

Engine (host API):

- `Interpreter.setDebugHandler` / `Engine.Session.setDebugHandler` — with a handler attached,
  each `debug` statement calls `DebugHandler.onBreak(DebugFrame)` **on the paused fiber, holding
  the baton**: the whole run freezes (workers, monitor ticks, sleep wakes) until the callback
  returns — a deliberate, documented exception to the no-blocking-on-baton contract, because a
  frozen world is what a breakpoint means. Sleep deadlines are absolute, so a long pause wakes
  overdue sleepers back-to-back on resume, in deadline order.
- `DebugFrame`: `line()`/`column()`, `eval(source)` — parse + execute **in the paused scope**
  (the innermost local frame is read and written; `return` echoes without unwinding;
  `break`/`continue` are swallowed so they cannot leak into the paused script's enclosing loop;
  a nested `debug` is a no-op — the debugger does not re-enter itself), `locals()`, `globals()`,
  and `quit()` → throws `DebugQuit` (an `Error`, like `AbortError`, invisible to script-level
  catches; carries no Coop latch, so an `Engine.Session` survives with all pre-abort state).
- Scope: breaks fire only on the root logical thread in NORMAL context. `debug` in workers and
  the monitor watchdog stays a no-op (no stdin from a worker; deferred).
- Deliberately not `execSnippet`: debugger evaluation keeps its hands off the session's
  top-level-return state (`hasExplicitReturn`/`returnValue`).

CLI:

- The REPL (bare `propertee2`), `:load <file>` (new — run a script into the session, state
  accumulates), and `propertee2 -i script.tee` (new — `python -i`: run the script in a REPL
  session, then stay in the REPL with its state) all attach the debugger: `debug` opens a
  `debug>` prompt in the paused scope — bare input evaluates there with the same multi-line
  continuation and echo rules as the REPL; `:c` continues, `:q` aborts the run keeping the
  session, `:vars`/`:globals` dump state, EOF resumes the run (piped input never hangs).
- Plain script mode (`propertee2 script.tee`) keeps `debug` a no-op — the spec's "normal
  execution" contract.

`DebugHandlerTest` (frame eval/mutation, top-level scope, return/break containment, re-entry
guard, worker/monitor exemption, DebugQuit session survival, error surfacing) + 6 piped
`ReplTest` scenarios. **126 fixtures / 377 tests green, 5× deterministic.**

## 0.21.0

**Spec v0.19.0 — `multi ... limit K`: a concurrency cap on the multi block** (grew out of a
worker-pool usability analysis, user-approved; design arc in ProperTee
`docs/design-draft-multi-limit.md`). Nearly non-breaking: `limit` becomes a reserved word (the
`elseif` class — scripts using it as an identifier stop parsing; zero occurrences across the
fixture corpus).

An optional `limit K` clause between the result variable and `do` caps how many workers run
concurrently. The natural one-thread-per-job worker pool becomes safe and self-balancing —
previously N jobs on K threads meant a hand-written striping idiom that could not rebalance
load and put no bound on concurrent `SHELL`/`HTTP` operations:

```
multi result limit 3 do
    loop job in ::jobs do
        thread $(job.name): runJob(job)
    end
end
```

- The limit expression is evaluated once at multi entry, in textual order — before the global
  snapshot and the setup phase (`MultiLimitTest` pins a `::` write inside the limit expression
  being visible to workers). It must be a **positive integer** (nominal, spec v0.14.0 — `limit
  2.0` is an error); zero/negative/decimal/non-number → positioned
  `multi limit must be a positive integer`. No "0 = unlimited".
- Setup is unchanged: `thread` statements still capture arguments and pre-register `"running"`
  entries; only body start is deferred. A waiting worker is externally indistinguishable from a
  running one — no new Result status, no host-observer change (all workers are announced
  up front, as before).
- Admission is deterministic: the first K spawn at multi start; each finishing worker (success
  or `[THREAD ERROR]`) admits the next **in spawn order**, on-baton
  (`Interpreter.runThreads` gating; the coop scheduler is unchanged). `K >=` spawn count ≡ no
  limit; `limit 1` = sequential in spawn order.
- The monitor watchdog does not consume a slot and observes waiting workers as `"running"`.
- Abort (0.16.0) composes: a worker dying of `AbortError` still admits the next, which aborts at
  its own first checkpoint — the chain guarantees every announced worker reaches a terminal
  observer state and the parent is always released (`FacadeTest` pins it).

Grammar: `parallelStmt : K_MULTI resultVar=ID? (K_LIMIT limitExpr=expression)? K_DO block
monitorClause? K_END`. Fixtures 126–129 (cap + admission order + `K >= N`, `limit 1`, zero,
decimal-nominal); conformance is now **126 fixtures**, byte-for-byte, deterministic over 5
repeated runs; **364 tests green**. The v1 façade needs no change (the clause flows through the
shared parser); v1 (propertee-java) is out of scope as usual.

## 0.20.0

**Spec v0.18.0 — whole-file & JSON file I/O: `READ_FILE` / `READ_JSON_FILE` / `WRITE_JSON_FILE`**
(user feature request; additive, non-breaking — same release class as 0.17.0's FIND family).
Three builtins completing the File-I/O group's symmetry, all HOST_GATED (off-baton via
`Coop.blocking`) and Result-returning:

- `READ_FILE(path)` — the counterpart `WRITE_FILE` never had: the whole file as one string
  (UTF-8, content-exact — no BOM stripping). `ok` with the content, `error` on a read failure.
  Large files should keep using the windowed `READ_LINES`.
- `READ_JSON_FILE(path)` — read + JSON-parse in one call, replacing the
  `JSON_PARSE(JOIN(UNWRAP(READ_LINES(path)), "\n"))` idiom. `ok` with the parsed value (same
  conversion as `JSON_PARSE`, first-class `null` included); `error` with the I/O failure's or
  the parser's message — the script keeps running either way. A leading UTF-8 BOM is ignored
  (RFC 8259 permits it; Windows editors add one — the old idiom choked on it).
- `WRITE_JSON_FILE(path, value)` — `READ_JSON_FILE`'s counterpart: serialize exactly as
  `JSON_FORMAT` would and write it (overwrite) with one trailing newline (a POSIX text file).
  The round-trip through `READ_JSON_FILE` is lossless.

Backed by a new `PlatformProvider.readFile` with a **default implementation** composing
`readLines` (newlines normalized to `\n` — lossless for JSON), so existing custom providers
keep working unchanged; `DefaultPlatformProvider` overrides it with a real whole-file
`Files.readString`. Fixtures 124–125 (temp-dir-injected like 85) + `FileIoErrorTest` corners
(BOM, missing file, parse error). Conformance is now **122 fixtures**, byte-for-byte,
deterministic over 5 repeated runs; **349 tests green**. Hosts pick the names up automatically
through `knownFunctionNames` (0.13.0).

## 0.19.0

**SHELL works out of the box in the CLI — `SimpleTaskRunner` ported from v1** (user request;
host/CLI only — zero language/spec change, the 120 fixtures are byte-identical). The v2 CLI had
dropped what the v1 CLI always wired: an in-process task runner. `SHELL("...")` under
`propertee2` (script mode **and** the 0.18.0 REPL) failed with the embedding default
`SHELL() requires a host-provided TaskRunner in this environment`.

- **`task.SimpleTaskRunner`** (propertee-core; ported from propertee-java 1.7.0, same
  semantics — the `TaskRunner` javadoc already named it): in-memory, in-process execution via
  `/bin/sh -c` (Linux/macOS; on a platform without `/bin/sh` the launch failure surfaces as the
  task's error output). Stdout/stderr captured by daemon drainer threads, capped at 1 MB per
  stream; `releaseTask` frees state immediately (SHELL calls it after extracting the result);
  `shutdown` force-kills leftover processes. No persistence/process groups/archival — hosts that
  need those keep providing their own runner (TeeBox's ManagedTaskEngine is unaffected).
- **CLI wiring only**: script mode and the REPL create one runner per invocation
  (`Engine.setTaskRunner`) and shut it down on exit. The bare `Engine` default stays
  `UnsupportedTaskRunner` — the embedding contract and conformance fixtures 72/78/80 are
  unchanged.
- Conformance untouched: **120 fixtures byte-for-byte, deterministic over 5 repeated runs;
  344 tests green** (real-`/bin/sh` SHELL tests added to `ShellTest`, plus CLI/REPL coverage).

## 0.18.0

**Interactive REPL + `Engine.Session` snippet API** (user request; host/CLI only — zero
language/spec change, the 120 fixtures are byte-identical; same release class as 0.9.0/0.13.0/0.16.0).

- **CLI**: bare `propertee2` (no script file) now starts a REPL on stdin. Globals and user
  functions persist across inputs; each input runs with full script semantics (`SLEEP`,
  `multi`/`thread`, builtins) as its own root fiber on one reusable Coop. An input whose parse
  fails **at end-of-input** (unclosed `if`/`loop`/`function` block, dangling operator) opens a
  `...>` continuation until the buffer parses — a blank line abandons it and reports the error.
  The value of a trailing bare expression (or a top-level `return`) is echoed in `PRINT` display
  form; the empty object `{}` — the language's "absence" — is not echoed. Script runtime errors
  print the script-mode `Runtime error:` line and the session continues. `:help`, `:exit`/`:quit`,
  Ctrl-D. Prompts/banner appear only on a terminal, so piped stdin produces clean output
  (`echo 'FIND("abcd","c")' | propertee2` → `[ 3 ]`). `-p` props apply to the session.
- **Host API**: `Engine.session(props[, platform], out, err)` → `Session.eval(snippet)` returns
  the echo value (Java `null` = nothing to echo — safe because the ProperTee `null` is the
  `JsonNull.NULL` singleton), `Session.globals()` for host inspection/injection between snippets.
  Engine restrictions/externals/task runner apply; the load-time rejection gate (spec v0.14.0)
  runs per snippet. Backed by `Interpreter.runSnippet` (run-identical semantics + echo capture)
  and `Parsing.SyntaxException.atEof()` (structural incomplete-input signal, no message sniffing).
- Conformance untouched: **120 fixtures byte-for-byte, deterministic over 5 repeated runs; 339
  tests green** (`EngineSessionTest` + `ReplTest` added).

## 0.17.0

**Spec v0.17.0 — plain-text position search: `FIND` / `FIND_FIRST` / `FIND_LAST`** (user feature
request). Additive, non-breaking. Three literal (non-regex) string-search built-ins reporting
1-based positions, registered in the PURE catalog (`Builtins.registerStringMatching`):

- `FIND(s, sub)` — array of **all** start positions, ascending, overlapping occurrences
  included (`FIND("aaa", "aa")` → `[ 1, 2 ]`); no occurrence → `[]`.
- `FIND_FIRST(s, sub)` / `FIND_LAST(s, sub)` — first/last position, `0` when absent (`0` never
  collides with a valid position under 1-based indexing). Overlap counting keeps the trio
  consistent: they are always the first/last element of `FIND`, and `FIND_LAST` agrees with
  `String.lastIndexOf`.
- Both arguments must be strings; an empty search string is a runtime error
  (`FIND() requires a non-empty search string`, positionless catalog form).

Positions are produced by integer arithmetic, so they are nominal integers (spec v0.14.0).
Fixtures 122 (`122_find_positions`) and 123 (`123_error_find_empty`); conformance is now
**120 fixtures**, byte-for-byte, deterministic over 5 repeated runs; 325 tests green. Hosts pick
the new names up automatically through `knownFunctionNames` (0.13.0) — TeeBox's editor lint
whitelists them with no host change.

## 0.16.0

**Cooperative run abort + carrier-slice yield.** Host API only — zero language/spec change (the
118 fixtures are byte-identical, verified over 5 repeated runs); same release class as 0.9.0's
`validate` and 0.13.0's `knownFunctionNames`. Motivation: a host (TeeBox) needs to stop a runaway
run (`infinite` loops whose condition never turns) and to keep one CPU-bound run from starving
every other run's virtual threads — JDK virtual threads are not time-sliced, so a spinning fiber
otherwise pins a carrier thread indefinitely.

- **Abort API**: `ProperTeeInterpreter.abort()` / `scheduler.Scheduler.abort()` (the v1-API
  façade surface TeeBox uses), backed by `Coop.abort()`/`coop.Scheduler.abort()`. Thread-safe,
  callable from any thread, latched (an abort issued before `execute` starts still applies).
  The aborted `execute` throws **`runtime.ProperTeeAborted`** — deliberately NOT a
  `ProperTeeError`, so hosts can record CANCELLED rather than FAILED.
- **Cooperative checkpoints**: the abort applies at statement boundaries, at every loop
  iteration (`Interpreter.runBody` — covering empty-body loops, which never reach a statement
  yield), on sleep wake (sleeping fibers are force-woken so a long `SLEEP` cannot delay the
  abort), when a `Coop.blocking` host call returns, and when a `multi` parent's children die.
- **Abort is not a script error**: the signal is `coop.AbortError extends Error`, structurally
  invisible to the `[THREAD ERROR]` wrap, the monitor tick catches, and the external-function
  Result wrap (all catch `RuntimeException` only). Aborted workers still reach a terminal
  thread-observer state (a cancelled run must not leave "running" thread entries in a host's
  run view), the guaranteed final monitor tick is skipped, and worker/monitor fibers die
  quietly. Pinned by new `CoopRuntimeTest`/`FacadeTest` cases.
- **Carrier-slice yield**: the same checkpoint calls `Thread.yield()` every 1024th time
  (`-Dpropertee2.coop.slice=N`, read once at startup), unmounting a compute-bound fiber so
  other runs' virtual threads get carrier time. The baton never moves — per-run determinism
  and the round-robin interleaving are untouched.
- Known limit (inherent to the cooperative model): a host call that never returns delays the
  abort until it does. In practice only `SHELL` without a timeout can block indefinitely — a
  TeeBox-style host kills the run's tasks alongside the abort; the bundled HTTP builtins have
  30-second connect/read timeouts.

**118 fixtures / 320 tests green.**

## 0.15.0

**Namespace cleanup — everything lives under `com.flatide.propertee2` now.** Host-API breaking,
no language/spec change (the 118 fixtures are byte-identical). The v1-API compatibility layer had
kept v1's original package names directly under `com.flatide` (`com.flatide.{core, interpreter,
platform, runtime, scheduler, task}` + the ANTLR-generated `com.flatide.parser`) — deliberate in
R1 so TeeBox could migrate without code changes, but bad namespace hygiene once the migration was
done. All of them moved to `com.flatide.propertee2.*`; the Maven coordinates are unchanged
(`com.flatide:propertee-core`).

- Ecosystem decision (user): v1 (propertee-java) takes `com.flatide.propertee.*` (shipped as its
  1.7.0), this runtime takes `com.flatide.propertee2.*`, and TeeBox follows this runtime only
  (import-only change, TeeBox 1.15.0).
- Migration for hosts: replace `import com.flatide.X` with `import com.flatide.propertee2.X` for
  the seven compat packages — mechanical; class names, behavior, and the exception surface
  (`com.flatide.propertee2.runtime.ProperTeeError`) are otherwise identical.

**118 fixtures / 312 tests green; TeeBox 202 green after the import sweep.**

## 0.14.0

**Spec v0.16.0 — the monitor is a watchdog thread.** The `monitor` clause is re-specified as an
automatically spawned **watchdog thread**: `monitor 500` sleeps 500 ms *between* iterations
(fixed-delay — which this runtime's fiber loop already did), follows the same purity rules as
worker threads, and observes the run through **captured snapshots**. Analyzed and adopted in
ProperTee `docs/design-draft-monitor-watchdog.md`; mildly breaking (details there).

- **Iteration scope**: each iteration now runs like a function invocation in a fresh local frame —
  local assignment, loops, and function calls work in the body (previously *any* assignment was a
  runtime error, and a latent bug hid function locals/params from bodies called out of a monitor).
  Locals do not carry over between iterations (persistent locals were considered and rejected —
  no init idiom exists; see the draft).
- **Worker purity**: `::` writes raise the same error as in a worker; the dedicated
  "read-only monitor" error is retired. Bare names are locals; the undocumented bare-name
  fallthrough to globals is removed (globals are read via `::`, as documented).
- **Capture, not live view**: the result-collection variable binds a `Values.deepCopy` snapshot
  taken as the iteration starts — consistent across suspension, mutation-proof; the next
  iteration captures fresh (running→done stays visible across iterations, fixture 56
  byte-identical).
- **Unchanged**: sleep-first fixed-delay cadence, guaranteed final iteration, `[MONITOR ERROR]`
  reporting, no setup-locals. `Mode.MONITOR` special cases in `Interpreter.lookupVar`/`assign`
  deleted; `ExecContext.injected` removed.

**Fidelity fix (review round 2): the global snapshot is taken at multi ENTRY again.** The spec
says "at multi entry" and v1/js snapshot before the setup phase, but this runtime's rewrite had
silently moved the deep copy after setup — a setup-phase `::` write was visible to its
workers/watchdog. Restored per the locked v1-fidelity decision (`Interpreter.execMulti`); no
existing fixture covered the corner, fixture 121 now pins it.

Fixture 32 rewritten (global-write error), 117–121 added (iteration locals/loops/function calls;
capture under suspension; nested `::g.x` member-write guard with the global left untouched; fresh
scope per iteration; entry-time snapshot) → **118 fixtures / 312 tests green, deterministic.**
119–121 came out of two post-ship review rounds (which also caught js-side purity holes — see
ProperTee `docs/design-draft-monitor-watchdog.md` §Post-ship review findings); the same review
flagged the local `docs/LANGUAGE.md` copy as contradicting the shipped semantics, so it is now
content-synced through v0.14.0–v0.16.0 (nominal number identity, ECMA display, load-time
rejection, CONTAINS, monitor watchdog — it had silently lagged at v0.13.0).

## 0.13.0

**Host API — enumerate the callable function names.** No language/spec change (same class of
release as 0.9.0's `validate`). Hosts that lint scripts before running them need the runtime's
name set: all-uppercase names are reserved for built-ins/host functions (spec v0.12.0), so an
ALL-CAPS call outside this set can never be a script function and is guaranteed to fail at call
time — a zero-false-positive typo check. First consumer: TeeBox 1.13.0's editor pre-check
("unknown function 'SHEL' (did you mean 'SHELL'?)").

- `Builtins.names()` — snapshot of the registered catalog names.
- Façade `BuiltinFunctions.knownFunctionNames()` — the interpreter-dispatched names + the full
  catalog (incl. host-gated/blocking — ENV, file I/O, HTTP, SHELL) + the host builtins registered
  on the instance. The set is wiring-independent (a bare catalog is enumerated).
- `Engine.INTERPRETER_DISPATCHED_NAMES` — extracted as the single source for
  `requireReplaceableName` and the façade (was an inline string chain).

Additive, non-breaking. **113 fixtures / 302 tests green** (+`FacadeTest.knownFunctionNames…`).

## 0.12.0

**Spec v0.15.0 — CONTAINS checks array membership.** Additive, non-breaking. `CONTAINS` now
accepts an array as its first argument and returns whether the second argument is an element —
`CONTAINS([1, 2, 3], 2)` → `true`. Membership uses the language's `==` (`Values.valuesEqual`), so
it is by value and deep for objects/arrays (`CONTAINS([{"a":1}], {"a":1})` → `true`) and strict
across types (`CONTAINS([1, 2], "2")` → `false`). The existing string-substring form is unchanged;
the built-in dispatches on the first argument's type (`Builtins.CONTAINS`). Fixture 116 →
**113 fixtures / 301 tests green**.

## 0.11.0

**Spec v0.14.0 — the number model & load-time rejection pinned** (ProperTee
`docs/design-draft-v1.0-gate.md`, the last open v1.0-gate item — item 4, plus a revision of item
2; tracked locally). The final corner the fixtures never covered. Breaking only in those corners —
all previously-covered behavior is byte-identical.

- **Integer vs decimal is nominal (provenance-based)**: a number's kind is fixed where it is
  produced, not by whether its value is whole. `2.0 * 1500000000` is the decimal `3000000000`
  (never overflows) while `2 * 1500000000` overflows; `JSON_PARSE`/`TO_NUMBER` of a `.`/`e`/`E`
  token is a decimal even when whole. This runtime **already conformed** (nominal typing, lexical
  data entry) — no identity code changed; the reference is the canonical model here. `SUM` over
  integers now joins the overflow rule (`Builtins.SUM`: was a silent `int` wrap, now a widened
  accumulator that raises `Integer overflow`).
- **Display is ECMA-262 `Number::toString`** (`TeeFormat.formatDouble` rewritten): shortest
  round-trip digits, plain form in `[1e-6, 1e21)`, exponential (`1e+21`, `1e-7`) outside — uniform
  across PRINT/TO_STRING/JSON_FORMAT. Everyday bands (`0.0001`, epoch-ms, `6000000000`) now render
  plain instead of leaking Java scientific notation (`1.0E-4`, `1.50000005E7`). Significant digits
  come from JDK 25 `Double.toString` (shortest for all normal + realistic values), reformatted to
  ECMA placement; the near-`Double.MIN_VALUE` subnormal zone is implementation-defined.
- **Blocked constructs are rejected at load** (`Engine.run` gains a pre-run `Validator.firstViolation`
  gate, wired only when restrictions are configured): a script naming any hidden keyword or ignored
  function — anywhere, dead branches and `thread` spawns included — does not run at all; refused
  before the first statement, on the first violation in document order. Same error string/position
  as the old runtime check (fixtures 73/74 byte-identical), so this replaces the v0.13.0
  worker-containment behavior. The `Engine.validate` host API (issue #9) still returns all
  violations. The v1 façade exposes no hiding, so it is unaffected.
- Fixtures: 111 rewritten (blocked `thread` spawn now rejects at load); 112 (dead-branch load
  reject), 113 (ECMA display bands), 114 (nominal identity), 115 (SUM overflow) added →
  **112 fixtures / 299 tests green**. TeeBox composite-build suite green (187) on the new display.

## 0.10.0

**Spec v0.13.0 — the edges pinned** (ProperTee `docs/design-draft-v1.0-gate.md`, the
v1.0-readiness gate; tracked locally, no tracker issues). Probing the envelope the fixtures never
covered found three-way cross-runtime divergence; now specified and enforced. Breaking only in
those corners — all previously-covered behavior is byte-identical.

- **Integer envelope (32-bit signed)**: out-of-range integer literals (`Integer literal out of
  range: …`, positioned — previously an unhandled `NumberFormatException` escaped with a raw
  stack trace) and overflowing `+`/`-`/`*`/unary `-` (`Integer overflow`, positioned — previously
  silent Java wrap-around) are runtime errors; `FLOOR`/`CEIL`/`ROUND` (previously silently
  clamped to MAX) and `ABS` of −2³¹ raise the same positionless catalog error. −2³¹ stays a
  legal value, reachable as `-2147483647 - 1`. Data conversion (`JSON_PARSE`/`TO_NUMBER`) still
  promotes beyond-range integrals to decimals. Integer member-access literals and the monitor
  interval follow the same literal rule.
- **Blocked-spawn containment**: this runtime already contained a blocked function's `thread`
  spawn in the worker; fixture 111 now pins it (v1/js change to match).
- **Interpreter-dispatched names reserved at the host boundary**:
  `Engine.registerExternal/Async/Pure`, `Interpreter.addRawBuiltin`/`addBlockingExternal`, and
  the v1 façade's `BuiltinFunctions.register/registerBlocking` all reject `PRINT`/`SLEEP`/
  `FAIL`/`UNWRAP` with an `IllegalArgumentException` at registration time.
- Fixtures 107–111 (limits happy path; arithmetic/literal/builtin overflow errors;
  thread-ignored containment) → **108 fixtures / 291 tests green**.

## 0.9.2

**v1-compat fidelity fixes (host output channels).** v1's engine is a two-channel contract — the
interpreter takes separate stdout/stderr print sinks, and exactly three kinds of lines go to
stderr: `[THREAD ERROR]` (v1 `Scheduler.java:428`), `[MONITOR ERROR]` (`:318,355`), and the
`iterationLimitBehavior="warn"` loop warning. The propertee2 engine had collapsed everything into
one sink, so the v1 façade delivered those lines to the host's *stdout* sink (TeeBox tags run-log
lines by stream — they were mis-tagged), and `"warn"` was silently ignored (a `warnLoops=true` run
that completed under v1 failed under v2). Same class of gap as 0.9.1's positioned messages.

- **Engine**: `Interpreter` gains an error channel (`setErrorSink`; defaults to the main sink) for
  `[THREAD ERROR]` / `[MONITOR ERROR]` / loop warnings, plus `setLoopLimitWarns(true)` — the v1
  `"warn"` behavior (print `Warning: Loop exceeded maximum iterations (N), stopping loop` on the
  error channel, stop that loop, continue the run).
- **Façade**: wires the host's stderr `PrintFunction` to the error channel and honors
  `iterationLimitBehavior="warn"` — the v1 contract restored; TeeBox needs no change.
- **CLI**: streams live through the new two-sink `Engine.run` overload — program output on stdout,
  diagnostics on stderr, matching the v1/js CLIs (`... 2>/dev/null` now agrees across all three
  runtimes). The runtime-error contract is unchanged: `Runtime error: ...` on stdout, exit 0.
- Conformance unchanged: the buffered `Engine.run` merges both channels in program order (all
  emission happens on the baton), so all 103 fixtures stay byte-identical. `FacadeTest` pins the
  stream routing and the warn behavior (278 tests).

## 0.9.1

**v1-compat fidelity fix (host-facing error messages).** In v1, the source position was baked into
the runtime exception's *message* (`createError` → `"Runtime Error at line L:C: <msg>"`), and hosts
like TeeBox store `e.getMessage()` as the run's `errorMessage`. The propertee2 engine keeps the
position separate (`value/TeeError.positioned()`), and the v1 façade rethrew the raw `TeeError` —
so hosts received the bare message, losing the position (an R-phase gap; surfaced by the TeeBox
run-result envelope work: a `FAIL(...)` run's envelope `value` had no `line:col`). The façade
(`com.flatide.interpreter.ProperTeeInterpreter.execute`) now converts at its boundary:
`TeeError` → `com.flatide.runtime.ProperTeeError` (v1's class, ported verbatim) carrying
`positioned()` as the message. Engine/CLI/conformance surfaces unchanged; `FacadeTest` pins the
contract.

## 0.9.0

Adds the **opt-in static validation pass for host restrictions** (ProperTee
[#9](https://github.com/flatide/ProperTee/issues/9)) — a host-API feature, no language change,
no spec version bump (like the #8 tooling batch).

- **`Engine.validate(source)`** scans the whole parse tree — dead branches included — and returns
  one `"line L:C: 'X' is not available in this environment"` entry per hidden-keyword construct /
  ignored-function call (empty = clean; `interp/Validator`). Sandboxing hosts can now reject a
  script before execution instead of discovering a forbidden construct when input steers into it.
- Default behavior unchanged: `run()` still enforces the same restrictions at runtime (backstop).
- Unit-tested (`ValidatorTest`, 5 tests: dead-branch detection, all six hideable keywords, elseif
  chain covered by hiding `if`, every call site reported, clean/no-restriction cases). Conformance
  fixtures deliberately unused — the pass is a host API call, not script execution.

All notable changes to `propertee2-java`. Value/type/scope/error semantics are pinned to the
ProperTee language spec (`flatide/ProperTee` LANGUAGE.md) — identical to the frozen
`propertee-java` v1.0.0 up to spec v0.6.0, with the deliberate spec v0.7.0 breaking batch from 0.3.0,
first-class `null` (spec v0.8.0) from 0.4.0, `elseif` (spec v0.9.0) from 0.5.0, Result
escalation (spec v0.10.0) from 0.6.0, pinned function-name resolution (spec v0.11.0) from 0.7.0,
and the reserved all-uppercase function namespace (spec v0.12.0) from 0.8.0.

## 0.8.0

Implements **spec v0.12.0 — the all-uppercase function namespace is reserved** (analyzed in
ProperTee `docs/design-draft-reserved-uppercase-namespace.md`, which grew out of a rejected
`sleep`-keyword proposal). **Breaking** for scripts that define all-uppercase functions.

- `function NAME` where NAME matches `^[A-Z][A-Z0-9_]*$` is now a definition-time runtime error
  (`Interpreter.defineFunction`, with the definition's line:col): ALL-CAPS is guaranteed to be
  built-in/host-provided, and script/built-in collisions become structurally impossible —
  superseding the v0.11.0 shadowing rule where built-ins are concerned.
- Fixtures: `104_user_function_shadowing` retired (premise gone), `75_range_step_eval_once`'s
  helper renamed (`STEP` → `step_fn`), `105_error_reserved_function_name` +
  `106_function_name_case` added → **103 fixtures**.
- Docs: LANGUAGE.md gains §Reserved Function Names and §Blocking and Suspension (the suspension
  model: SLEEP is the smallest primitive; waits compose on top of it; async externals get the
  same `Coop.blocking` contract).

## 0.7.0

Implements **spec v0.11.0 — function-name resolution pinned**: host-blocked check → script-defined
functions → built-ins/externals, so a script-defined function shadows any same-named built-in or
external. **No code change** — this runtime already resolved names in that order (ignored →
script functions → `PRINT`/`SLEEP`/`FAIL`/`UNWRAP` → host externals → catalog); the spec now
guarantees it, and the new fixture `104_user_function_shadowing` pins it (102 fixtures total).
The v1/js runtimes switched from builtins-first to script-first in the same spec batch.

## 0.6.0

Implements **spec v0.10.0 — Result escalation (`FAIL`/`UNWRAP`) and genuine Results** (analyzed in
ProperTee `docs/design-draft-result-handling.md`; adopted without a tracker issue by user decision).
**Non-breaking**: no grammar/keyword changes, no existing behavior changes, all previous fixtures
byte-identical. No host-API change.

- **Five new built-ins**: `FAIL(message)` raises a runtime error at the call site (the escalation
  primitive — inside a `multi` worker it fails only that thread); `UNWRAP(res[, msg])` unwraps an
  ok Result or escalates with `TO_STRING(res.value)`; `OK(v)`/`ERR(v)` construct genuine Results;
  `IS_RESULT(x)` observes the origin. `FAIL`/`UNWRAP` are dispatched at the interpreter level
  (like `PRINT`/`SLEEP`) so their errors carry the call site's line:col.
- **Genuine-Result origin brand** (`value/TeeResult`, a `LinkedHashMap` subclass): every Result the
  runtime creates — Result-returning built-ins, external-function wrapping, multi collection, and
  `OK`/`ERR` — is branded; `Values.deepCopy` preserves the brand; JSON never produces it. Invisible
  to `TYPE_OF`/display/JSON/equality — only `UNWRAP` and `IS_RESULT` observe it. (The HTTP
  envelope, previously a hand-built map, now goes through the `Result` factory.)
- Conformance: 5 new fixtures (99–103) → **101 fixtures, 263 tests green, deterministic**.
  `docs/LANGUAGE.md` synced to spec v0.10.0.

## 0.5.0

Implements **spec v0.9.0 — `elseif`** (ProperTee issue
[#3](https://github.com/flatide/ProperTee/issues/3)). Nearly non-breaking — `elseif` becomes a
reserved word (see the migration note in `docs/LANGUAGE.md` §Changelog); existing nested
`else if ... end` chains keep working. No host-API change.

- **Lua-style `elseif`**: one chain, one `end`. Conditions are checked top to bottom; the first
  `true` arm wins and later conditions are not evaluated (and so not type-checked). The strict
  boolean rule (spec v0.7.0) applies to each evaluated condition; hiding the `if` keyword covers
  the whole chain.
- Grammar: `K_ELSEIF` token + `(K_ELSEIF elseifConds+=expression K_THEN elseifBodies+=block)*`
  (synced with the canonical `flatide/ProperTee` grammar).
- Conformance: 2 new fixtures (97–98) → **96 fixtures, 253 tests green, deterministic**.
  `docs/LANGUAGE.md` synced to spec v0.9.0.

## 0.4.0

Implements **spec v0.8.0 — first-class `null`** (ProperTee issue
[#4](https://github.com/flatide/ProperTee/issues/4)), added so JSON round-trips losslessly.
**Breaking for scripts** — see the migration note in `docs/LANGUAGE.md` §Changelog (`null` is now a
reserved word; `JSON_PARSE` stops normalizing JSON `null` to `{}`). No host-API change.

- **`null` literal and value type.** The design principle is **no implicit null**: the language never
  produces `null` (missing arguments and bare `return` still yield `{}`); it enters only via the
  `null` literal or data (`JSON_PARSE`, host values). Represented by the immutable `JsonNull.NULL`
  singleton in `value/`.
- **Inert data semantics.** Equality works (`null == null` true, `null == {}` false),
  `TYPE_OF(null)` → `"null"`, displays/JSON-formats as unquoted `null`. Conditions, logic,
  arithmetic, and member access on `null` are runtime errors via the existing spec v0.7.0
  strictness — no null propagation.
- **Lossless JSON.** `JSON_PARSE` preserves JSON `null`; `JSON_FORMAT` emits `null`.
- Grammar: `K_NULL` token + `NullAtom` (synced with the canonical `flatide/ProperTee` grammar).
- Conformance: 4 new fixtures (93–96), 1 updated (84_json) → **94 fixtures, 249 tests green,
  deterministic**. `docs/LANGUAGE.md` synced to spec v0.8.0.

## 0.3.0

Implements the **spec v0.7.0 breaking-change batch** (ProperTee issues
[#1](https://github.com/flatide/ProperTee/issues/1)/[#2](https://github.com/flatide/ProperTee/issues/2)/[#5](https://github.com/flatide/ProperTee/issues/5)/[#6](https://github.com/flatide/ProperTee/issues/6)/[#7](https://github.com/flatide/ProperTee/issues/7)).
**Breaking for scripts** — see the migration note in `docs/LANGUAGE.md` §Changelog. Hosts (TeeBox)
should review scripts before upgrading; no host-API change.

- **Strict conditions** (#1): a non-boolean `if`/`loop` condition raises
  `Condition requires a boolean value. Got <type>` instead of being silently falsy.
- **Short-circuit `and`/`or`** (#2): left to right; the right operand is not evaluated (side effects
  included) when the left side decides. Operand type errors report only the evaluated operand.
- **`RANDOM(max)` removed** (#5): single-argument calls raise `RANDOM() requires zero or two
  arguments`; use `RANDOM(0, max - 1)` for the old meaning.
- **`SLICE(arr, start, count)`** (#6): the third argument is a count (was a 1-based inclusive end in
  practice), unified with `SUBSTRING`/`READ_LINES`. Migrate `SLICE(a, s, e)` → `SLICE(a, s, e - s + 1)`.
- **Strict `LEN`** (#7): non-collections raise `LEN() requires a string, array, or object argument`.
- Conformance: 6 new fixtures (87–92), 3 updated (11/28/64) → **90 fixtures, 241 tests green,
  deterministic**. `docs/LANGUAGE.md` synced to spec v0.7.0 (header now follows spec versioning).

## 0.2.0

Restores the v1 HTTP builtins that were missing from the propertee2 builtin catalog (HTTP calls were
dead in embedded hosts such as TeeBox). Minor bump — the host interface gains a method.

- **`HTTP_GET`, `HTTP_POST`, `HTTP` builtins.** Registered as `Kind.BLOCKING`, so the interpreter runs
  them off the baton via `Coop.blocking` (design §3.1). They return the v1 Result shape
  `{status, ok, value:{status, body, headers}}` — a non-2xx response is `ok=false` with the real
  status/body, a transport failure is `ok=false` with `status=0`. `HTTP_POST` serializes an object
  body to JSON; options accept the `headers`/`header` alias and a `timeout`.
- **Host `PlatformProvider` gains `httpRequest` (+ an `HttpResponse` record).** `DefaultPlatformProvider`
  implements it over `HttpURLConnection` (timeouts, redirects, error-stream read, disconnect in
  `finally`). This is a new method on the host interface — direct implementers must add it.
- **`PlatformAdapter` bridges the v1 `com.flatide.platform.PlatformProvider` HTTP** to the host seam, so
  a v1-API host (e.g. TeeBox's `TeeBoxPlatformProvider`) exposes HTTP with no application-code change.
- Covered by `FacadeHttpBuiltinTest` (real loopback server; GET/POST/404/generic/transport-failure/
  JSON-body/header-alias through the façade path TeeBox uses).

## 0.1.0

First release of the Java 25 virtual-thread cooperative runtime. **Passes the full v1 conformance
suite — all 84 `.tee/.expected` fixtures, byte-for-byte and deterministic.**

### Runtime
- Recursive tree-walk interpreter (no stepper / `AsyncPendingException` replay machine).
- Production **Coop** cooperative runtime: one virtual thread per logical thread, a single baton
  (only one fiber runs at a time → purity, lock-free, determinism), deterministic round-robin
  hand-off, wake timer, and per-fiber context via `ScopedValue`. **Zero preview API dependencies**
  (`StructuredTaskScope` is still preview on JDK 25 and is avoided; `multi` is hand-rolled).
- `Coop.blocking` contract: `SLEEP`, host I/O, and external functions release the baton
  ("release → block → re-acquire") so blocking never freezes the scheduler — and async statement
  replay is gone (leading side effects run exactly once).
- `multi` / `thread` / `monitor`: isolated setup phase, read-only global snapshot (worker purity),
  statement-boundary interleaving, `{status,ok,value}` result collection (auto `#N` + dynamic keys),
  live monitor ticks, and `[THREAD ERROR]` / `[MONITOR ERROR]` reporting.

### Language & builtins
- Full value model — `Integer`/`Double` (division always `Double`), `String`, `Boolean`,
  insertion-ordered objects, 1-based arrays, no null (`{}`), COW deep-copy at boundaries, v1-exact
  display vs JSON formatting, and v1-exact runtime-error messages with positions.
- Builtin catalog: math, type, string + string-matching/regex, array + sort, object, JSON
  (parse/format), timing, `ENV`, file I/O, and `SHELL`/`SHELL_CTX` (core-only without a host
  TaskRunner).

### Host integration
- Built-in properties (`-p` / `_PROPS`), `PlatformProvider` (`DefaultPlatformProvider` for env +
  filesystem), external functions (`registerExternal` / `registerExternalAsync` /  `registerPure`,
  args & return deep-copied), and keyword/function hiding (`setHiddenKeywords` /
  `setIgnoredFunctions`).

### Tooling
- JDK 25 Gradle build (ANTLR visitor codegen, no preview flags); `Engine` embedding API and a
  `propertee2` CLI (`-p` props, `--version`, `--help`).

### Not in 0.1.0 (post-1.0)
- Real `SHELL` / HTTP / Task execution (requires a host TaskRunner).
- `StructuredTaskScope`-based `multi` (swap in once STS leaves preview).
- A `core` / `cli` module split (currently a single artifact).
