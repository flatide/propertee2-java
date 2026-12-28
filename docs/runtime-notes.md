# propertee2-java runtime notes

The language is specified in [`LANGUAGE.md`](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md)
in the ProperTee repository, and this repository keeps no copy of it. propertee2-java 0.63.1
implements spec **v0.48.0**; [Spec versions and releases](#spec-versions-and-releases) gives the
release that implemented each version.

These notes say how this runtime carries out the spec: the classes behind a rule, the Java host
API, and the fixtures that pin a behavior. Each heading is the name of the spec section a note
belongs to and links to it. Until 0.51.0 they were runtime notes inside `docs/LANGUAGE.md`, this
repository's annotated copy of the spec.

## [`null` is the empty object](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#null-is-the-empty-object)

`null` is `value/JsonNull.NULL`: one immutable `Map` with no entries (spec v0.41.0; a class of its
own, not a `Map`, from 0.4.0 until 0.53.0). Being a `Map`, it goes wherever an object goes with no
code of its own — `Values.typeName`, `Values.valuesEqual`, `LEN`, `KEYS`, a loop,
`HAS_KEY`/`GET`. `TeeFormat.display` and `TeeFormat.json` ask for it before they ask for a `Map`,
and write `null`. `Values.deepCopy` and `Values.materialize` pass it through, which is how the
writing stays with the value and how a host still receives the one object: a run's result for
`return null` is `JsonNull.NULL`.

A member written into `null` cannot go into that object. `Interpreter.assign` asks
`resolveContainer` where the container is held — `Held`: a scope and a name, an object and a key,
or an array and a position — and puts an ordinary object holding the member there. A `put` that
reaches `JsonNull.NULL` any other way is a bug, and throws `UnsupportedOperationException`.

For a host, `instanceof Map` is true of `JsonNull.NULL`: where the two must be told apart — a
serializer — ask for `JsonNull` first, as `TeeFormat.json` does. The REPL echoes `null` though it
does not echo `{}`, and `-p null` is refused as not a JSON object. Fixtures `93`–`96`,
`192_null_empty_object` and `193_error_null_as_object`.

## [Integer vs decimal is nominal (spec v0.14.0)](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#integer-vs-decimal-is-nominal-spec-v0140)

The kind maps directly onto the boxing in `value/Values` — `Integer`/`Long` against `Double`; the
kind is the box.

## [The integer range (spec v0.13.0, widened in v0.33.0)](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#the-integer-range-spec-v0130-widened-in-v0330)

**0.42.0.** `Values.MAX_INTEGER`, `fitsInteger` and `integer(long)` — an integer is boxed as an
`Integer` within 32 bits, as before, and as a `Long` beyond; a value that was a `Double` past 32
bits, such as `MILTIME()`, now reaches a host as a `Long`. `Interpreter.parseIntLiteral` and
`numeric` (`Math.multiplyExact`, then the range check); `Builtins.intResult` for
FLOOR/CEIL/ROUND/TRUNC without digits. A host's `Long` gets its box in `Values.deepCopy` — on
external results, the v1 façade's raw builtin results and injected properties — and one beyond the
range becomes the nearest `Double`, as `Values.fromLong` does for file sizes and times. Fixtures
107–110, 115, 157.

## [Loops](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#loops)

**0.63.0** (spec v0.48.0). `Interpreter.iterableValues` / `iterableEntries` deep-copy the collection
when a loop starts, and the loop takes each element out of that copy for the loop variable. There is
no second copy, and what the body puts into the variable (`row.text = READ_FILE(...)`) can be
collected as soon as the loop goes on; a loop that kept the elements would hold all of it until it
ended (`LoopMemoryTest`). An array of `FILE_LINES` that nothing has loaded is streamed instead
([Going through a file line by line](#going-through-a-file-line-by-line)). Fixtures
`203_loop_over_changed_collection` and `204_loop_goes_over_a_copy`.

## [Debug Statement](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#debug-statement)

**0.22.0, 0.23.0.** This runtime's CLI REPL — including `:run`/`:debug` and
`propertee2 -i script.tee` — is a host debug mode: `debug` opens a pdb-style `debug>` prompt that
evaluates in the paused scope (`:c` continues, `:q` aborts the run keeping the session; 0.23.0 adds
stepping `:n`/`:s`/`:r`, the `:w` call stack, and line breakpoints `:b [line]` / `:bd`, settable
at both prompts). Hosts get the same via the `DebugHandler`/`DebugFrame` API
(`Engine.Session.setDebugHandler`, `debugBreakpoints()`; since 0.26.0 also on the v1-compat façade
— `ProperTeeInterpreter.setDebugHandler`/`debugBreakpoints()` — so a façade host like TeeBox can
debug-rerun a script). Plain script mode stays a no-op.

- Since 0.28.0/spec v0.22.0, breaks also fire inside `multi` workers. The frame exposes the
  logical thread id/name; stepping remains on the worker that armed it. The monitor watchdog is
  deliberately excluded: `debug` in a monitor body remains a no-op.
- Since 0.29.0 a STEP stop also auto-displays the function returns the step crossed
  (`DebugFrame.returns()` — the REPL echoes `f returned <value>`, DAP lists `(return) f`
  pseudo-variables in Locals); a host API only, no language change.
- Since 0.31.0 the REPL re-runs a loaded script with `:run [file]`, restarts it paused at the
  first statement with `:debug [file]` (`Engine.Session.eval(source, pauseAtEntry)`), and prints it
  with line numbers via `:list [file]`; a re-run re-resolves the script's imports against their
  current stored content with fresh module globals.
- Since 0.34.0 `:load <file>` only loads: it reads and syntax-checks the script and makes it the
  default for `:run`/`:debug`/`:list` without running it, so breakpoints can be set before the
  first run. `propertee2 -i script.tee` still runs the script first, like `python -i`.
- Since 0.58.0 a value a person asks for is shown as JSON (`Main.show`, which is
  `TeeFormat.json`): the REPL's echo and the `debug>` prompt's, `:vars`, `:globals`,
  `f returned <value>`, and the DAP server's `evaluate` results and variable values. Until then
  they were in `PRINT`'s display form, `{ "test": 'hello' }`. And `--show-result` works in a
  session: a script it runs (`-i`, `:run`, `:debug`, a DAP launch) is followed by
  `Engine.Session.result()` as one line of JSON — the last snippet's top-level `return` value,
  else the session's `result` global, else `{}`.

## [Recursion](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#recursion)

**0.47.0.** This runtime lets script function calls nest 64 deep. The call that would be the 65th
is a runtime error at that call — `Function calls exceeded maximum depth (64). Check for a function
that calls itself without end.` — and it fails the run, or the thread inside `multi`, like any
other runtime error. The count goes on into an imported function and into a `multi` worker, which
starts at the depth of its block. Calls to built-in and host functions do not count. The spec
leaves the depth to the runtime: a script should not rely on a particular one.

## [Name Resolution](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#name-resolution)

Registering an external under an interpreter-dispatched name is refused by
`Engine.requireReplaceableName`, enforced in `Engine.register*`,
`Interpreter.addRawBuiltin`/`addBlockingExternal`, and the v1 façade's `BuiltinFunctions.register*`.
The full dispatch order is ignored functions → script functions →
`PRINT`/`PRINTF`/`SLEEP`/`FAIL`/`UNWRAP`/`STOP_THREAD`/`KILL_THREAD`/`PROGRESS` → host externals →
builtin catalog.

## [Reserved Function Names](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#reserved-function-names)

Enforced in `Interpreter.defineFunction`, before registration, with the definition's line:col.

## [Modules that import](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#modules-that-import)

`ModuleLoader` loads the imports of the entry and of its modules depth first, in the order they are
written (spec v0.47.0). A module's own checks — syntax, load-time rules, function names — come before
its imports, so the first error is the first one met on that way. The resolver's answer is kept per
`ModuleRequest` and the `ModuleInstance` per identity (`util.file.2`), which is what makes a run have
one of each; the path of modules being loaded finds a circle. A `ModuleInstance` holds its own
aliases, and a call looks its alias up in the module it stands in
(`Interpreter.resolveCallModule`). `modulesByIdentity` holds every module of the run, so a `multi`
snapshots the ones only another module imports too.

In a session, `Interpreter.resolveModules` keeps the modules that the aliases not re-imported use, and
gives a module loaded again to those that use it in the same version. A circle is looked for among the
modules a snippet loads, not through the ones the session keeps. Fixture `200_nested_imports`, `ImportTest`.

## [Concurrency Limit (`limit`)](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#concurrency-limit-limit)

Admission happens on the scheduler baton at the finishing worker's completion point
(`Interpreter.runThreads`), so the interleaving is deterministic and the host `abort()` (0.16.0)
unwinds never-admitted workers through the same chain — every announced worker reaches a terminal
thread-observer state.

## [Monitor Clause](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#monitor-clause)

- The watchdog is literally a fiber — `Interpreter.runThreads` spawns it like a worker, looping
  `coop.sleep(interval)` → body.
- The guaranteed final iteration runs when the in-flight sleep expires.
- A monitor body may suspend — `SLEEP` and blocking calls are legal there — while workers keep
  completing.

## [Thread Progress](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#thread-progress)

**0.60.0** (spec v0.45.0). `PROGRESS` is dispatched by the interpreter (`doProgress`), since it
has to know the thread it is called in. `ExecContext.progressSlot` is whose progress a call gives:
a worker's own `MultiRun.Slot`, in a monitor the slot of the thread that runs the block (read on
that thread when the block starts, so a monitor inside a monitor gives the same thread's), and
null for the main thread. The value is copied into `Slot.progress`, and the monitor's capture
copies it from there into the thread information (`WorkerShellObservation.monitorValue`). Fixture
`198_progress`.

A host is told at every call: `Interpreter.ThreadObserver.progress(id, value)`, with id 0 for the
main thread — on the baton, so it has to be quick. The v1 façade puts the value in the thread's
`ThreadContext.progress` and calls `SchedulerListener.onThreadUpdated`, which it had not called
until now; the context keeps the value, so `onThreadCompleted` and `onThreadError` still carry the
last progress. The main thread's progress is kept nowhere else: no script can read it.

## [Stopping a Thread](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#stopping-a-thread)

**0.51.0.** Each worker has a `MultiRun.Slot`; `STOP_THREAD`/`KILL_THREAD` are dispatched by the
interpreter (`doStopThread`). A stop is a per-fiber request on the scheduler
(`Scheduler.requestStop`): the fiber throws `ThreadStop` — an `Error`, as `AbortError` is — at the
abort's stop points and also right after it is handed the baton at a statement boundary, and the
thread's function call (`callUserInContext`, the worker's first script call) runs the `onstop`
block before its frame is popped. A SHELL command is ended through `Builtins.Interrupts`: the
scheduler runs the kill on a thread of its own, and the CLI's `SimpleTaskRunner` kills the
command's process tree. A host listener sees the thread end as `ThreadState.STOPPED`
(`onThreadCompleted`); `Interpreter.ThreadObserver.stopped` defaults to `error` for an observer
that does not know the state. A host stops one worker with `ProperTeeInterpreter.stopThread(id,
kill)` (`Interpreter.stopThread`): the request is carried out on the baton by a short-lived fiber
(`Scheduler.runOnBaton`), so it reaches a run whose threads all wait at once.

## [SLEEP](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#sleep)

**Fully cooperative.** `SLEEP` — and host I/O / external functions — is cooperative **wherever it
appears**: as a statement, inside an `if`/`loop`/function body, **and mid-expression**
(`x = worker()`, `a + worker()`, an `if`/`loop` condition, a loop iterable, a function argument).
The Java call stack is the continuation, so the fiber suspends in place and other `multi` workers
and `monitor` ticks keep advancing during the wait; loops also yield between iterations. There is
**no eager fallback and no statement replay** — side effects before a blocking/async call in the
same statement run **exactly once**.

(The frozen Java 7/8 `propertee-java` v1 had eager seams here — expression-position `SLEEP` fell
back to a blocking `Thread.sleep`, and async statement-replay ran leading side effects twice. This
Java 25 virtual-thread runtime resolves them; see
[`java25-vthread-runtime-design-ko.md`](java25-vthread-runtime-design-ko.md).)

## [Blocking and Suspension](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#blocking-and-suspension)

All of these route through the same `Coop.blocking` contract — release the baton → block
off-baton → re-acquire ([design](java25-vthread-runtime-design-ko.md) §3.1).

## [Formatted output](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#formatted-output)

`Builtins.format` is the catalog's `FORMAT` and, under its own name, `PRINTF`'s text; `PRINTF`
itself is `Interpreter.doPrintf`, beside `doPrint`, writing to the same output sink — the façade's
stdout `PrintFunction`, so TeeBox collects it as run stdout. Fixtures 148–150.

## [Number patterns](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#number-patterns)

`Builtins.NumberPattern` parses a pattern and `Builtins.shape` writes the number with
`value/DecimalDigits` — `scaled(2)` for `%`, then the `round` and `fixed` that `ROUND` with
`digits` uses. Fixtures 152 and 154.

## [Aligning text](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#aligning-text)

`Builtins.align`; the columns come from `value/DisplayWidth`, whose two tables — 370 zero-width
and 123 double-width ranges — the JavaScript runtime holds verbatim. Fixtures 153–154.

## [Rounding to digits](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#rounding-to-digits)

`Builtins.rounding`; `value/DecimalDigits` takes the shortest digits from `Double.toString` — the
digits `TeeFormat` displays — rounds that digit string, and reads the result back with
`Double.parseDouble`, so the decimal-to-double step is the platform's correctly rounded
conversion, as in the JavaScript runtime. Fixtures 145–147.

## [Numeric text](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#numeric-text)

`Builtins.toNumber` matches the trimmed text against `DECIMAL_NUMERAL` first, so the `1f`,
`0x1p3`, `NaN`, and `Infinity` forms that `Double.parseDouble` reads and the non-ASCII digits that
`Long.parseLong` reads never reach them. Fixtures 136–137.

## [Regular expressions](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#regular-expressions)

`Builtins.matchObject` builds the match object — `position` is `Matcher.start() + 1`, `named`
follows `Matcher.namedGroups()` sorted by group number — and `REGEX_FIND_ALL` repeats
`Matcher.find()`. Fixtures 141–144.

## [Array Functions](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#array-functions)

`CONTAINS` on an array is the same built-in as on a string (`Builtins.CONTAINS`), dispatched on the
first argument's type; membership is `Values.valuesEqual`. Fixture 116.

## [Numbers and JSON](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#numbers-and-json)

`TeeFormat.json` throws `NotJsonException` at the first number that is not finite and
`TeeFormat.firstNonFinite` gives its place; `Builtins.json` turns the two into the error. Hosts
that serialize a value themselves can call `firstNonFinite` first, as the CLI's `--result-only`
does: a result holding one goes to stderr — `propertee2: the result contains NaN at result.list.2,
which JSON cannot represent` — with exit code 1. Fixtures 155–156.

## [Going through a file line by line](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#going-through-a-file-line-by-line)

**0.35.0.** The array is `value/LazyLines`. A loop streams it through `Interpreter.streamLoop` in
64 KB chunks (`value/LineReader`), opening and closing the file per chunk through
`PlatformProvider.readAt`, so nothing stays open across a statement switch, a `SLEEP` or a
debugger pause. Every read goes through `Interpreter.ioGate`, which releases the baton
(`Coop.blocking`) on a running fiber outside a debugger pause and reads in place otherwise (a host
thread, code already off the baton, the all-stop pause). A whole-use load and a `LEN` are one
blocking unit each; a snapshot value shared by `multi` workers is loaded once under its own
monitor. Host boundaries — the top-level `return`, `Engine.Outcome.result()`, external function
arguments, `TypeChecker.deepCopy` — read the array in full (`Values.materialize`). A copy of an array
not read yet shares the recipe; once read, the script may have put objects into it, so since 0.63.1
a copy (`LazyLines.copy`, `Values.materialize`) is a deep one like any array's. The limits are
`Engine.setFileLinesLimits` / the façade's `setFileLinesLimits`; the change detection also counts
this run's own `WRITE_FILE`/`WRITE_LINES`/`WRITE_JSON_FILE`/`DELETE_FILE` per path
(`Builtins.noteRewrite`), which no size or timestamp could reveal.

## [File encodings](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#file-encodings)

**0.57.0** (spec v0.43.0), **closed in 0.59.0** (spec v0.44.0). `value/TextEncoding` is the
encoding a call names. `TextEncoding.of(name)` looks the name up, with a-z read as A-Z, in a table
of the spec's eleven names and takes nothing else: the JDK has about a hundred more charsets that
keep ASCII as it is and dozens of aliases for these six, and none of them is an encoding of the
language (0.57.0 and 0.58.0 resolved the name with `Charset.forName` and took them all). Each of
the eleven maps to a JDK charset by its canonical name. Two are not the JDK's own for that
charset: it gives `CP949` to IBM's code page of that number — its `Cp949` reads the byte 0x5C as a
won sign and lacks the Hangul syllables Windows added — so `CP949` and `MS949` map to
`x-windows-949`, which is what the names mean everywhere else. `EUC-KR` and `x-windows-949` come
from the JDK's `jdk.charsets` module; on a runtime image built without it they are unsupported
encodings.

Decoding and encoding are strict (`CodingErrorAction.REPORT`) and report a
`TextEncoding.Mismatch` (an `IOException`): `decode(bytes)` with the first line that is not valid,
`encode(text)` with the first character that has no bytes. A file is split into lines byte by
byte and each line decoded on its own (`value/LineReader`, which `FILE_LINES` already used for
UTF-8), so the line number costs nothing; `LineReader.window` is the `READ_LINES` window, which
passes over the lines before `start` without decoding them.

UTF-8, named or not, still goes through the provider's text methods (`readFile`, `readLines`,
`writeFile`, `appendFile`). Another encoding is decoded and encoded by the runtime, and the
provider only moves bytes: reads go through `readAt`, as `FILE_LINES` reads do, and writes through
the new `writeBytes(path, bytes, append)`, a default method on both `PlatformProvider` interfaces
that writes the file directly — a provider that virtualizes or restricts files overrides it, as it
does `readAt`. The text is encoded before `writeBytes` is called, which is why a character the
encoding lacks leaves the file untouched.

The CLI's provider (`host/DefaultPlatformProvider`) reads UTF-8 with the same two classes, so
`READ_FILE`, `READ_LINES` and `READ_JSON_FILE` name the line that is not valid UTF-8 (they
returned the JDK's `Input length = 1`), and `READ_LINES` no longer fails on a line outside its
window. It reads a stream to its end rather than to a size, so a pipe or a `/proc` file reads as
before. **The v1 façade's provider (TeeBox) reads UTF-8 the same way since this release.** Until
then `platform.DefaultPlatformProvider` read through an `InputStreamReader`, so bytes that are not
valid UTF-8 became U+FFFD and the call succeeded, and — the v1 interface having no whole-file
read — `READ_FILE` was put together from the file's lines, so `\r\n` came back as `\n` and a
final line terminator was dropped. It now reads with the same two classes; the v1 interface has a
`readFile(path)` default method (the lines joined, for a provider written before it) that
`DefaultPlatformProvider` overrides with a real whole-file read; and a v1 failure whose cause is
a `TextEncoding.Mismatch` is passed on by `interpreter/PlatformAdapter` as that, so the message
is the spec's. Fixture 197, `TextEncodingTest`, `FileEncodingTest`.

## [Listing a directory](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#listing-a-directory)

**0.36.0, 0.37.0.** Both default providers list through `host/DirListing`: one `readAttributes`
per entry for `LIST_DIR` (on failure a `NOFOLLOW_LINKS` read tells a link that cannot be followed
from a real failure), and one `NOFOLLOW_LINKS` read (an `lstat`) per entry for `LIST_DIR_NAMES`,
which never touches what a link points to (0.37.0; 0.36.0 read no entry and gave the names alone).
The glob is Java's `FileSystem.getPathMatcher("glob:...")` syntax, applied by the
`DirectoryStream`. The v1 façade's `platform.DefaultPlatformProvider` (TeeBox) lists the same way;
before 0.36.0 it listed a link that cannot be followed as an empty `"file"`, a directory with its
on-disk size, and an unreadable directory as empty. Without a pattern `LIST_DIR` still calls a
provider's one-argument `listDir`; the pattern and `LIST_DIR_NAMES` calls are default methods on
both `PlatformProvider` interfaces, so an existing provider gets them from its own listing.
`listDirNames` returns entries since 0.37.0 (`List<String>` in 0.36.0) — by default those of
`listDir(path, pattern)`, whose links are followed.

**0.56.0** (spec v0.42.0). A pattern that holds several is read by `host/NamePattern`:
`NamePattern.split` gives the patterns — a `,` or `;` separates two unless it follows a backslash
or stands inside `[...]` or `{...}`, and spaces next to a separator are dropped — and a name
matches when the path matcher of any one of them matches it. `DirListing` filters the
`DirectoryStream` with it, and the default `listDir(path, pattern)` of both `PlatformProvider`
interfaces uses it too. A provider still receives the script's `pattern` string as it is, so one
that matches names itself reads it with `new NamePattern(pattern)`; a single pattern is read
exactly as before.

**0.61.0** (spec v0.46.0). The options are read and applied in the built-in
(`Builtins.Listing`), after the provider has listed: a provider's `listDir` and `listDirNames`
still return every entry, hidden ones included, so a host's own provider follows the options
without a change. Hidden entries are therefore still examined, and `LIST_DIR` still follows every
link whatever `type` asks for — on a directory of many links `LIST_DIR_NAMES` stays the fast one.
Fixture `199_list_dir_options`, `ListDirTest`.

## [Shell](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#shell)

**0.48.0.** Started with `--show-shell`, the `propertee2` CLI also writes a command's output to
stderr while the command runs, line by line; what `SHELL` returns is the same. TeeBox shows a
task's output on the run page.

**0.58.0.** `propertee2 --show-shell --dap` does the same for a debugged script: the DAP server
hands the task runner a stream whose every flush becomes an `output` event of category `stderr`
(`Dap.ShellOutput`; a character a long line was cut inside waits for its other bytes). The option
is the command line's, not the launch request's.

## [Genuine Results, `FAIL`, and `UNWRAP`](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#genuine-results-fail-and-unwrap)

The brand is `value/TeeResult`, a `LinkedHashMap` subclass — hosts embedding the engine can
`instanceof`-check values they receive.

## [Async External Functions](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#async-external-functions)

In this runtime an external call **releases the baton** (it runs through `Coop.blocking`), so
blocking I/O — database queries, HTTP requests, file reads — does not freeze other ProperTee
threads. Register with `registerExternal()` (the default, baton-safe); `registerExternalAsync()` is
a kept-for-familiarity alias, and `registerPure()` opts a guaranteed non-blocking function back
onto the baton for speed. Arguments and the return value are deep-copied, so a host function may
mutate either without affecting script state.

```java
// Java host — register on the Engine. Return a value (wrapped into Result.ok) or throw
// (wrapped into Result.error). registerExternal runs through Coop.blocking, so blocking is fine.
engine.registerExternal("DB_QUERY", args -> database.execute((String) args.get(0)));
```

From the script side, an external call looks identical to a builtin:

```
// the script doesn't know (or care) whether GET_BALANCE is pure or blocking
res = GET_BALANCE("alice")
if res.ok == true then
    PRINT("Balance:", res.value)
end
```

- A blocking external **releases the baton**: the calling fiber suspends, other `multi` workers
  and `monitor` ticks keep advancing, and the call resumes in place (the Java call stack is the
  continuation — no statement replay, so leading side effects run once). Outside a `multi` block
  there are simply no other fibers to run.
- Results use the Result pattern: `{ok: true, value: ...}` on success,
  `{ok: false, value: "error message"}` on failure. A thrown exception is wrapped as
  `Result.error(message)`.
- The frozen Java 7/8 v1 forbade async calls inside `monitor` bodies and more than one async call
  per statement (a consequence of its statement-replay scheme). This runtime has neither
  restriction.
- `Engine.registerExternalAsync` takes no timeout: a host wraps its own timeout and returns
  `Result.error` or throws.

## [Host Environment Restrictions](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#host-environment-restrictions)

```java
// Java host (propertee2-java)
engine.setHiddenKeywords(java.util.Set.of("multi", "loop"));
engine.setIgnoredFunctions(java.util.Set.of("SHELL"));
```

- Load-time rejection: `Engine.run` gates on `Validator.firstViolation` before the Coop scheduler
  starts, only when restrictions are configured; the v1-compat façade exposes no hiding, so it is
  unaffected.
- `Engine.validate(source)`, the host API that returns every violation, is `interp/Validator`,
  added in 0.9.0; syntax errors throw `Parsing.SyntaxException` as usual.
- `Engine.check(source)` (0.54.0; the CLI's `--check`) refuses as a run would before its first
  statement — the syntax, this gate and the spec's load-time rules, then the imports through the
  module resolver — and runs nothing.

## [`onerror`](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#onerror)

**0.46.0.** A failed run throws its `TeeError` as before; when the handler ran, `TeeError.handler()`
is set — a `HandlerOutcome` with `kind()` `RETURNED`, `FAILED` or `STOPPED`, the returned `value()`
and the handler's `error()` — and the error was already reported, through
`Engine.setFailureReporter`/`Interpreter.setFailureReporter`, else as `Runtime error: <report>` on
the error sink, so a host that prints errors skips one whose `handler()` is set. `column()` counts
from 1 and `col()` keeps ANTLR's count from 0. A stop asked for before the error throws
`AbortError` instead. The v1-compat façade carries how the handler ended on
`ProperTeeError.handlerEnd()` (`RETURNED`, `FAILED` or `STOPPED`; `null` when none ran, as
`handled()` says), its value on `handlerResult()` and the error that ended it on `handlerError()`,
and applies the load-time checks (`LoadChecks`) before the first statement; `ProperTeeAborted`
still means stopped. A host builtin's exception (`addRawBuiltin`, the façade's custom builtins) is
a runtime error at its call, so the handler sees it.

**0.52.0 (spec v0.40.0).** `onerror` and `onstop` are tokens of their own (`K_ONERROR`,
`K_ONSTOP`) with rules `errorHandler` and `stopHandler` (`ErrorHandlerStmt`, `StopHandlerStmt`),
each with an optional `name`; `on` is an `ID` again. `runHandler` binds the name to the error
object with `bindLocal` (a global, as top-level code) and sets no `_ERROR`; `runOnStop` binds
`onstop`'s name in the function's frame to `{message}`, the `MultiRun.Slot.stopMessage` the first
accepted stop left (`Stopped by thread 'k'`, `Stopped by the monitor`, `Stopped by the host`, or
`Stopped because thread 'k' was stopped` for a stop passed down to a nested block).
`doStopThread` takes one key or a `List` of keys and an optional reason (`TeeFormat.display`, as
`FAIL` coerces); a reason is passed down to nested blocks as it is. `stoppedValue` gives a stopped
entry what the block returned unless that is an empty map, else the stop's message. `LoadChecks`
keeps only the placement rules; the two-word forms are syntax errors
(`Parsing.SyntaxException`).

**0.52.1.** The end of a thread's function is a stop point: `callUserInContext` calls
`Scheduler.stopPoint()` after the thread function's body or `return`, before the frame is popped,
so a self-stop in the last statement or the `return` runs the `onstop` block there and drops the
return value; the worker wrapper calls it again after `invokeNamed`, for a built-in as the
thread's function. `runOnStop` calls it after the block's body or `return` as well, so a
`KILL_THREAD` the block asks for itself drops what the block returned and the entry keeps the
stop's message. An error in the statement that asked for the stop is thrown before any of these
points, so the thread ends in that error.

## [Number display (spec v0.14.0)](https://github.com/flatide/ProperTee/blob/main/LANGUAGE.md#number-display-spec-v0140)

`TeeFormat.formatDouble` reformats JDK `Double.toString` digits into the ECMA layout.

## Spec versions and releases

The release that first implemented each spec version (the details are in
[`CHANGELOG.md`](../CHANGELOG.md)):

| Spec | propertee2-java |
| --- | --- |
| v0.48.0 | 0.63.0 |
| v0.47.0 | 0.62.0 |
| v0.46.0 | 0.61.0 |
| v0.45.0 | 0.60.0 |
| v0.44.0 | 0.59.0 |
| v0.43.0 | 0.57.0 |
| v0.42.0 | 0.56.0 |
| v0.41.0 | 0.53.0 |
| v0.40.0 | 0.52.0 |
| v0.39.0 | 0.51.0 |
| v0.38.0 | 0.50.0 |
| v0.37.0 | 0.46.0 |
| v0.36.0 | 0.45.0 |
| v0.35.0 | 0.44.0 |
| v0.34.0 | 0.43.0 |
| v0.33.0 | 0.42.0 |
| v0.32.0 | 0.41.0 |
| v0.31.0 | 0.40.0 |
| v0.30.0 | 0.39.0 |
| v0.29.0 | 0.38.0 |
| v0.28.0 | 0.37.0 |
| v0.27.0 | 0.36.0 |
| v0.26.0 | 0.35.0 |
| v0.25.0 | 0.33.0 |
| v0.24.0 | 0.32.0 |
| v0.23.0 | 0.30.0 |
| v0.22.0 | 0.28.0 |
| v0.21.0 | 0.27.0 |
| v0.20.0 | 0.25.0 |
| v0.19.0 | 0.21.0 |
| v0.18.0 | 0.20.0 |
| v0.17.0 | 0.17.0 |
| v0.16.0 | 0.14.0 |
| v0.15.0 | 0.12.0 |
| v0.14.0 | 0.11.0 |
| v0.13.0 | 0.10.0 |
| v0.12.0 | 0.8.0 |
| v0.11.0 | 0.7.0 |
| v0.10.0 | 0.6.0 |
| v0.9.0 | 0.5.0 |
| v0.8.0 | 0.4.0 |
| v0.7.0 | 0.3.0 |
| v0.6.0 and before (the v1 contract) | 0.1.0; the HTTP built-ins from 0.2.0 (`PlatformProvider.httpRequest`) |

What the copy's changelog recorded about this runtime:

- **v0.26.0** — fixtures 138–139.
- **v0.19.0** — fixtures 126–129, and `MultiLimitTest`/`FacadeTest` for the corners: the cap is a
  host-side concurrency counter, the limit is evaluated before the snapshot, an error releases its
  slot, and the abort chain.
- **v0.18.0** — fixtures 124–125, and `FileIoErrorTest` for the BOM, missing-file and parse-error
  corners.
- **v0.17.0** — fixtures 122–123.
- **v0.16.0** — this runtime's fiber loop already slept between iterations, so the spec came to
  describe the implementation. Its snapshot had drifted to after the setup phase (a setup-phase
  `::` write was visible to the workers); 0.14.0 took it at `multi` entry again
  (`Interpreter.execMulti`, fixture 121). Fixture 32 rewritten, 117–121 added.
- **v0.15.0** — fixture 116.
- **v0.14.0** — nominal typing already held (the `Integer`/`Double` box), so no identity code
  changed; `SUM` over integers got a widened accumulator (`Builtins.SUM`); `TeeFormat.formatDouble`
  was rewritten for the ECMA display; `Engine.run` gained the pre-run gate
  (`Validator.firstViolation`). Fixture 111 rewritten, 112–115 added.
- **v0.13.0** — this runtime used to wrap or clamp integers silently, and an oversized literal even
  escaped as a raw `NumberFormatException`; a blocked function reached through a `thread` spawn
  already failed only that worker (fixture 111). Fixtures 107–111.
- **v0.12.0** — fixture 104 retired with the shadowing premise, 75's helper renamed, 105 and 106
  added. A stub for a built-in is a host external (`Engine.registerExternal`) or a lowercase
  wrapper.
- **v0.11.0** — this runtime already resolved script functions first, so nothing changed here
  (fixture 104 pinned it).
- **v0.10.0** — names resolved in the order ignored functions → script functions →
  `PRINT`/`SLEEP`/`FAIL`/`UNWRAP` → host externals → builtin catalog, so script functions shadowed
  all five and host externals only `OK`/`ERR`/`IS_RESULT`.
- Before spec v0.7.0 the copy's changelog followed the release numbers of propertee-java (v1),
  v0.7.0 to v1.0.0, rather than the spec's.
