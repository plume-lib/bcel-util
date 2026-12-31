package org.plumelib.bcelutil;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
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
     * Defines a class.
     *
     * @param bytes the contents of a class file
     * @return the class that {@code bytes} represents
     */
    Class<?> define(byte[] bytes) {
      return defineClass(null, bytes, 0, bytes.length);
    }
  }

  /**
   * A class that the tests modify. The tests replace the first call to {@link #ten} in a method by
   * code that contains branches. In each method, that call is at a boundary of the live range of
   * some local variable.
   */
  public static final class LiveRanges {

    /** Do not instantiate. */
    private LiveRanges() {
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
   * In a method of {@link LiveRanges}, replaces the first call to {@link LiveRanges#ten} by code
   * that contains branches and that computes 1. Then loads the resulting class, which verifies it,
   * and calls the method.
   *
   * @param name a method name, such as "localStarts"
   * @param arg the argument to pass to the method
   * @return the result of the modified method
   * @throws IOException if there is trouble modifying the method
   * @throws ReflectiveOperationException if there is trouble reading or calling the method
   */
  private static Object replaceCallAndRun(String name, int arg)
      throws IOException, ReflectiveOperationException {
    ClassGen cg = new ClassGen(Repository.lookupClass(LiveRanges.class));
    Method method = Fixtures.nonNull(cg.containsMethod(name, "(I)J"), "method " + name);
    MethodGen mg = new MethodGen(method, cg.getClassName(), cg.getConstantPool());
    InstructionList il = mg.getInstructionList();

    Subject subject = new Subject();
    subject.pool = cg.getConstantPool();
    subject.setCurrentStackMapTable(mg, cg.getMajor());
    subject.fixLocalVariableTable(mg);
    InstructionHandle call = il.getStart();
    while (!(call.getInstruction() instanceof INVOKESTATIC)) {
      call = call.getNext();
    }
    subject.replaceInstructions(mg, il, call, pushOneWithBranches());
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
}
