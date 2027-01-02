package org.plumelib.bcelutil;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.util.function.Function;
import org.apache.bcel.Repository;
import org.apache.bcel.classfile.Method;
import org.apache.bcel.generic.ClassGen;
import org.apache.bcel.generic.GOTO;
import org.apache.bcel.generic.IFEQ;
import org.apache.bcel.generic.INVOKESTATIC;
import org.apache.bcel.generic.InstructionConst;
import org.apache.bcel.generic.InstructionHandle;
import org.apache.bcel.generic.InstructionList;
import org.apache.bcel.generic.MethodGen;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.junit.jupiter.api.Test;

/** Tests for {@link InstructionListUtils}. */
final class InstructionListUtilsTest {

  /** Creates an InstructionListUtilsTest. */
  InstructionListUtilsTest() {}

  /** Gives the tests an instance of the abstract class under test. */
  private static final class Subject extends InstructionListUtils {
    /** Creates a Subject. */
    Subject() {}
  }

  /** Defines classes from bytes. */
  private static final class BytesClassLoader extends ClassLoader {
    /** Creates a BytesClassLoader. */
    BytesClassLoader() {}

    /**
     * Defines the class that {@code bytes} represents.
     *
     * @param bytes the contents of a class file
     * @return the class that {@code bytes} represents
     */
    Class<?> define(byte[] bytes) {
      return defineClass(null, bytes, 0, bytes.length);
    }
  }

  /**
   * A class that the tests modify. A test replaces one instruction of a method. That instruction is
   * the first call to a static method, or the last instruction if the method does not call a static
   * method. In most of the tests, the new code contains branches, so that the modified method needs
   * new stack map entries.
   */
  public static final class MethodsToModify {

    /** Do not instantiate. */
    private MethodsToModify() {
      throw new Error("Do not instantiate");
    }

    /**
     * Returns 10.
     *
     * @return 10
     */
    public static long ten() {
      return 10;
    }

    /**
     * Returns {@code ten() + p}. The live range of {@code p} starts at the call.
     *
     * @param p an integer
     * @return {@code ten() + p}
     */
    public static long parameterStarts(int p) {
      return ten() + p;
    }

    /**
     * Returns {@code ten() + 2 * p}. The live range of {@code twice} starts at the call.
     *
     * @param p an integer
     * @return {@code ten() + 2 * p}
     */
    public static long localStarts(int p) {
      int twice = 2 * p;
      long t = ten();
      return t + twice;
    }

    /**
     * Returns {@code ten() + p}, if {@code p} is non-negative. The live range of {@code i} ends at
     * the call, which is a branch target.
     *
     * @param p a non-negative integer
     * @return {@code ten() + p}
     */
    public static long localEndsAtBranchTarget(int p) {
      int count = 0;
      for (int i = 0; i < p; i++) {
        count++;
      }
      long t = ten();
      return t + count;
    }

    /**
     * Returns {@code ten() + p}, if {@code p} is positive. The live range of {@code x} ends at the
     * call, which is not a branch target.
     *
     * @param p a positive integer
     * @return {@code ten() + p}
     */
    public static long localEndsAtNonTarget(int p) {
      int result = 0;
      {
        int x = p > 0 ? p : 0;
        if (p > 0) {
          result++;
        }
        result += x - 1;
      }
      long t = ten();
      return t + result;
    }

    /**
     * Returns the maximum of {@code p} and 11. The live range of {@code n} extends to the end of
     * the method. The last instruction is a {@code goto} to the start of the loop, which reads
     * {@code n}.
     *
     * @param p an integer
     * @return the maximum of {@code p} and 11
     */
    public static long localLiveToEnd(int p) {
      int n = p;
      while (true) {
        if (n > 10) {
          return n;
        }
        n++;
      }
    }

    /**
     * Returns {@code ten() + 2 * p}. A local variable that occupies 2 slots is live at the call,
     * and so is a local variable with a higher index.
     *
     * @param p an integer
     * @return {@code ten() + 2 * p}
     */
    public static long wideLocal(int p) {
      long wide = p;
      int narrow = p;
      long t = ten();
      return t + wide + narrow;
    }

    /**
     * Returns {@code ten() + 2 * p + 3}, if {@code p} is positive. At the call, {@code s} is live.
     * It uses the same slot as {@code x}, which is live at the last stack map entry before the
     * call.
     *
     * @param p a positive integer
     * @return {@code ten() + 2 * p + 3}
     */
    public static long slotChangesType(int p) {
      int sum = p;
      {
        int x = p;
        if (p > 0) {
          x++;
        }
        sum += x;
      }
      String s = "ab";
      return s.length() + ten() + sum;
    }

    /**
     * Returns {@code ten() + 2 * p + 3}, if {@code p} is positive. At the call, {@code s} is live.
     * It uses the same slot as {@code x}, which is live at the last stack map entry before the
     * call. After the call, an uninitialized object is on the operand stack at a branch target.
     *
     * @param p a positive integer
     * @return {@code ten() + 2 * p + 3}
     */
    public static long uninitializedOnStackAfterSlotChangesType(int p) {
      int sum = p;
      {
        int x = p;
        if (p > 0) {
          x++;
        }
        sum += x;
      }
      String s = "ab";
      long t = ten();
      return new StringBuilder(p > 0 ? sum : 1).capacity() + s.length() + t;
    }

    /**
     * Returns {@code v} if {@code s} is null, and {@code -v} otherwise.
     *
     * @param s a string
     * @param v an integer
     * @return {@code v} if {@code s} is null, and {@code -v} otherwise
     */
    public static long negateIfNonNull(@Nullable String s, long v) {
      return s == null ? v : -v;
    }

    /**
     * Returns {@code ten() + p}. At the call to {@code ten()}, null is on the operand stack.
     *
     * @param p an integer
     * @return {@code ten() + p}
     */
    public static long nullOnStack(int p) {
      return negateIfNonNull(null, ten()) + p;
    }

    /**
     * Throws IllegalStateException.
     *
     * @throws IllegalStateException always
     */
    public static void throwException() {
      throw new IllegalStateException();
    }

    /**
     * Returns {@code p}. The {@code try} block contains only one instruction, which is the call.
     *
     * @param p an integer
     * @return {@code p}
     */
    public static long callIsWholeTryBlock(int p) {
      try {
        throwException();
      } catch (IllegalStateException e) {
        return p;
      }
      return -1;
    }
  }

  /**
   * Returns code that contains branches, and that pushes the long 1 onto the stack.
   *
   * @return code that pushes the long 1 onto the stack
   */
  private static InstructionList pushOneWithBranches() {
    InstructionList il = new InstructionList();
    il.append(InstructionConst.ICONST_0);
    InstructionHandle one = il.append(InstructionConst.LCONST_1);
    InstructionHandle end = il.append(InstructionConst.NOP);
    il.insert(one, new IFEQ(one));
    il.insert(one, InstructionConst.LCONST_0);
    il.insert(one, new GOTO(end));
    return il;
  }

  /**
   * In a method of {@link MethodsToModify}, replaces the first call to {@link MethodsToModify#ten}
   * by code that contains branches and that computes 1. Then loads the resulting class, which
   * verifies it, and calls the method.
   *
   * @param name a method name, such as "localStarts"
   * @param arg the argument to pass to the method
   * @return the result of the modified method
   * @throws IOException if there is trouble modifying the method
   * @throws ReflectiveOperationException if there is trouble reading or calling the method
   */
  private static Object replaceCallAndRun(String name, int arg)
      throws IOException, ReflectiveOperationException {
    return replaceAndRun(
        name, arg, InstructionListUtilsTest::firstStaticCall, call -> pushOneWithBranches());
  }

  /**
   * Returns the first call to a static method in {@code il}.
   *
   * @param il the instructions of a method that calls a static method
   * @return the first call to a static method in {@code il}
   */
  private static InstructionHandle firstStaticCall(InstructionList il) {
    InstructionHandle call = il.getStart();
    while (!(call.getInstruction() instanceof INVOKESTATIC)) {
      call = call.getNext();
    }
    return call;
  }

  /**
   * In a method of {@link MethodsToModify}, replaces one instruction. Then loads the resulting
   * class, which verifies it, and calls the method.
   *
   * @param name a method name, such as "localStarts"
   * @param arg the argument to pass to the method
   * @param chooser returns the instruction to replace, given the instructions of the method
   * @param replacer returns the new code, given the instruction to replace
   * @return the result of the modified method
   * @throws IOException if there is trouble modifying the method
   * @throws ReflectiveOperationException if there is trouble reading or calling the method
   */
  private static Object replaceAndRun(
      String name,
      int arg,
      Function<InstructionList, InstructionHandle> chooser,
      Function<InstructionHandle, InstructionList> replacer)
      throws IOException, ReflectiveOperationException {
    ClassGen cg = new ClassGen(Repository.lookupClass(MethodsToModify.class));
    Method method = Fixtures.nonNull(cg.containsMethod(name, "(I)J"), "method " + name);
    MethodGen mg = new MethodGen(method, cg.getClassName(), cg.getConstantPool());
    InstructionList il = mg.getInstructionList();

    Subject subject = new Subject();
    subject.pool = cg.getConstantPool();
    subject.setCurrentStackMapTable(mg, cg.getMajor());
    subject.fixLocalVariableTable(mg);
    subject.buildUninitializedNewMap(il);
    InstructionHandle ih = chooser.apply(il);
    subject.replaceInstructions(mg, il, ih, replacer.apply(ih));
    subject.updateUninitializedNewOffsets(il);
    subject.createNewStackMapAttribute(mg);
    mg.setMaxStack();
    mg.setMaxLocals();
    cg.replaceMethod(method, mg.getMethod());

    Class<?> modified = new BytesClassLoader().define(cg.getJavaClass().getBytes());
    @SuppressWarnings("nullness:argument") // the method is static, so it has no receiver
    Object result = modified.getMethod(name, int.class).invoke(null, arg);
    return Fixtures.nonNull(result, "result of " + name);
  }

  @Test
  void replaceInstructionAtStartOfParameter() throws Exception {
    assertEquals(6L, replaceCallAndRun("parameterStarts", 5));
  }

  @Test
  void replaceInstructionAtStartOfLocal() throws Exception {
    assertEquals(11L, replaceCallAndRun("localStarts", 5));
  }

  @Test
  void replaceInstructionAtEndOfLocalAtBranchTarget() throws Exception {
    assertEquals(6L, replaceCallAndRun("localEndsAtBranchTarget", 5));
  }

  @Test
  void replaceInstructionAtEndOfLocalAtNonTarget() throws Exception {
    assertEquals(6L, replaceCallAndRun("localEndsAtNonTarget", 5));
  }

  @Test
  void replaceLastInstructionWithLocalLiveToEnd() throws Exception {
    Object result =
        replaceAndRun(
            "localLiveToEnd",
            5,
            InstructionList::getEnd,
            last -> {
              // The new code has no effect, other than that of the instruction that it replaces.
              InstructionList newIl = pushOneWithBranches();
              newIl.append(InstructionConst.POP2);
              newIl.append(new GOTO(((GOTO) last.getInstruction()).getTarget()));
              return newIl;
            });
    assertEquals(11L, result);
  }

  @Test
  void replaceInstructionWithWideLocal() throws Exception {
    assertEquals(11L, replaceCallAndRun("wideLocal", 5));
  }

  @Test
  void replaceInstructionAfterSlotChangesType() throws Exception {
    assertEquals(14L, replaceCallAndRun("slotChangesType", 5));
  }

  @Test
  void replaceInstructionBeforeUninitializedOnStack() throws Exception {
    assertEquals(14L, replaceCallAndRun("uninitializedOnStackAfterSlotChangesType", 5));
  }

  @Test
  void replaceInstructionWithNullOnStack() throws Exception {
    assertEquals(6L, replaceCallAndRun("nullOnStack", 5));
  }

  @Test
  void replaceOnlyInstructionOfTryBlock() throws Exception {
    Object result =
        replaceAndRun(
            "callIsWholeTryBlock",
            5,
            InstructionListUtilsTest::firstStaticCall,
            call -> {
              InstructionList newIl = new InstructionList();
              newIl.append(InstructionConst.NOP);
              newIl.append(call.getInstruction());
              return newIl;
            });
    assertEquals(5L, result);
  }
}
