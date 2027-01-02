# BCEL-Util change log

## 9.9.9 (2026-08-??)

- Tested under Java 27.
- Requires Java 21 to run.
- In `InstructionListUtils`:
  - renamed `append_inst()` to `appendInst()`
  - renamed `build_il()` to `buildIl()`
  - renamed `delete_instructions()` to `deleteInstructions()`
- Deprecated `BcelUtil.javaVersion`; use `Runtime.version().feature()` instead.
- For a method that has no subroutines (JSR or RET instructions), `StackVer`
  no longer records execution chains, which took time and space quadratic in
  the length of the method.  As a result, a `StackVer` rejection message for
  such a method does not show the execution flow that led to the error.
- `StackVer` accepts a method in which control flow paths that join disagree
  about whether a local variable holds an uninitialized object.
- `StackMapUtils.fixLocalVariableTable` creates separate local variables if stack
  map entries show that a slot's type changes, such as from an object to an integer.
- `InstructionListUtils.replaceInstructions` creates correct stack map entries
  if the replaced instruction is at the start or end of the live range of a
  local variable, if a `long` or `double` local variable is live, if a local
  variable reuses the slot of one of a different type, or if `null` is on the
  operand stack.
- `InstructionListUtils.replaceInstructions` keeps all the new code within a
  `try` block if the replaced instruction is the only one in the `try` block.

## 2.0.0 (2026-08-05)

- Requires Java 17 to run.

## 1.2.4 (2026-03-05)

- Tested under Java 25.
- Compiles and runs under Java 8.
- Deprecate `BcelUtil.postpendToArray()`.

## 1.2.3 (June 5, 2025)

- Tested under Java 24.
- Compiles and runs under Java 8.

## 1.2.2 (May 15, 2023)

- Tested under Java 20.
- No longer compiles under Java 8, but still runs under Java 8.

## 1.2.1 (December 13, 2022)

Removed deprecated methods:

- `add_new_argument`
- `fetch_current_stack_map_table`
- `classnameToType`

Removed problematic dependency on `error_prone_core`.

## 1.2.0 (December 12, 2022)

Changed naming convention from snake_case to camelCase, which is idiomatic in Java.
This is a huge incompatibility with the previous version, 1.1.16.

## 1.1.16 (October 12, 2022)

- Compiles and runs under Java 18.
- `BcelUtil.javaVersion` works on early access releases.

## 1.1.15 (June 29, 2022)

- Now supports Groovy-generated class files.

## 1.1.14 (December 29, 2021)

- Builds and runs under JDK 17, but not JDK 16.
  (Still builds and runs under JDK 8 and 11.)

## 1.1.13 (July 22, 2021)

- Builds and runs under JDK 16.  (Still builds and runs under JDK 8 and 11.)
- Improved handling of gaps (missing local vars) in local variable table.

## 1.1.12 (May 28, 2021)

- Fix exception handler processing for insert instruction list

## 1.1.11 (May 5, 2021)

- SimpleLog supports logging to a file

## 1.1.10

- Update dependencies
- Tweak documentation

## 1.1.9

- Fixed bug in stack map processing
- Prefer new method `binaryNameToType` to `classnameToType`

## 1.1.8

- Add new static field `BcelUtil.javaVersion`

## 1.1.7

- Prefer new method `fqBinaryNameToType` to `classnameToType`

## 1.1.5

- Reduce dependencies

## 1.1.4

- Use reflection-util package instead of signature-util
- Reduce size of diffs against Apache BCEL

## 1.1.0

- Deprecate JvmUtil class; use Signature class instead
- Improve efficiency of string operations

## 1.0.0

- Require Java 8
- Improve code that processes uninitialized new instructions
