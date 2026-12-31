package org.plumelib.bcelutil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.plumelib.bcelutil.Fixtures.methodGen;

import org.apache.bcel.Const;
import org.apache.bcel.Repository;
import org.apache.bcel.classfile.JavaClass;
import org.apache.bcel.classfile.Method;
import org.apache.bcel.generic.ClassGen;
import org.apache.bcel.generic.CodeExceptionGen;
import org.apache.bcel.generic.InstructionConst;
import org.apache.bcel.generic.InstructionList;
import org.apache.bcel.generic.MethodGen;
import org.apache.bcel.generic.ObjectType;
import org.apache.bcel.generic.Type;
import org.apache.bcel.verifier.VerificationResult;
import org.apache.bcel.verifier.structurals.LocalVariables;
import org.apache.bcel.verifier.structurals.OperandStack;
import org.apache.bcel.verifier.structurals.UninitializedObjectType;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.junit.jupiter.api.Test;

/** Tests for {@link StackVer}. */
final class StackVerTest {

  /** Creates a StackVerTest. */
  StackVerTest() {}

  @Test
  void everyFixtureMethodVerifies() {
    for (Method m : Fixtures.javaClass.getMethods()) {
      // Look the method up by signature as well as name, because the fixture declares overloads
      // (two constructors), for which a lookup by name alone is ambiguous.
      MethodGen mg = methodGen(m.getName(), m.getSignature());
      StackVer sv = new StackVer();
      VerificationResult vr = sv.do_stack_ver(mg);
      assertEquals(
          VerificationResult.VERIFIED_OK,
          vr.getStatus(),
          () -> "verification of " + m.getName() + " failed: " + vr.getMessage());
      assertTrue(
          sv.get_stackTypes().toString().startsWith("Instruction 0:"),
          () -> "no stack types recorded for " + m.getName());
    }
  }

  @Test
  void aLoopIsVerifiedAndItsStackRecorded() {
    MethodGen mg = methodGen("sum");
    StackVer sv = new StackVer();
    assertEquals(VerificationResult.VERIFIED_OK, sv.do_stack_ver(mg).getStatus());

    // The verifier records the stack at every reachable instruction.  "sum" ends with ireturn,
    // whose stack holds the single int being returned.
    String printed = sv.get_stackTypes().toString();
    assertTrue(printed.contains("stack:  {int}"), printed);
  }

  @Test
  void anExceptionHandlerStartsWithTheThrowableOnTheStack() {
    MethodGen mg = methodGen("parseOrDefault");
    StackVer sv = new StackVer();
    assertEquals(VerificationResult.VERIFIED_OK, sv.do_stack_ver(mg).getStatus());

    int handlerOffset = mg.getExceptionHandlers()[0].getHandlerPC().getPosition();
    OperandStack atHandler = sv.get_stackTypes().get(handlerOffset);
    assertEquals(
        1, atHandler.size(), "an exception handler starts with the exception on the stack");
    assertEquals("java.lang.NumberFormatException", atHandler.peek().toString());
  }

  @Test
  void aConstructorHasAnUninitializedObjectBeforeSuperIsCalled() {
    MethodGen mg = methodGen("<init>", "(I)V");
    StackVer sv = new StackVer();
    assertEquals(VerificationResult.VERIFIED_OK, sv.do_stack_ver(mg).getStatus());

    // Local 0 ("this") is uninitialized at the start of a constructor, until the delegating
    // constructor call runs.  StackTypes prints such a type as "uninitialized-object".
    String printed = sv.get_stackTypes().toString();
    assertTrue(printed.contains("uninitialized-object"), printed);
  }

  @Test
  void getStackTypesReflectsTheMostRecentVerification() {
    StackVer sv = new StackVer();

    sv.do_stack_ver(methodGen("getValue"));
    String forGetValue = sv.get_stackTypes().toString();

    sv.do_stack_ver(methodGen("sum"));
    String forSum = sv.get_stackTypes().toString();

    assertTrue(
        forGetValue.length() < forSum.length(),
        "sum has more instructions than getValue: " + forGetValue + " / " + forSum);
  }

  @Test
  void stackTypesRecordTheParameterTypes() {
    MethodGen mg = methodGen("parseOrDefault");
    StackVer sv = new StackVer();
    sv.do_stack_ver(mg);

    // parseOrDefault is static and takes (String, int), so those are locals 0 and 1 on entry.
    String printed = sv.get_stackTypes().toString();
    assertTrue(printed.contains("locals: {java.lang.String, int"), printed);
  }

  /** A class whose method stores an uninitialized object in a local variable. */
  public static final class UninitializedLocalInTry {

    /** Do not instantiate. */
    private UninitializedLocalInTry() {
      throw new Error("Do not instantiate");
    }

    /**
     * Returns a new StringBuilder, or null if its capacity would be negative. The compiled code
     * stores the uninitialized StringBuilder in a local variable, because an argument to the
     * constructor is a {@code switch} expression that contains a {@code try} statement. The handler
     * of the outer {@code try} statement is reachable both from code before that store and from
     * code after it.
     *
     * @param s a string that might represent an integer
     * @param useFallback true if this method uses the capacity 1 rather than parsing {@code s}
     * @return a new StringBuilder, or null
     */
    public static @Nullable StringBuilder create(String s, boolean useFallback) {
      try {
        return new StringBuilder(
            switch (useFallback ? 1 : 0) {
              case 0 -> {
                try {
                  yield Integer.parseInt(s);
                } catch (NumberFormatException e) {
                  yield 2;
                }
              }
              default -> 1;
            });
      } catch (NegativeArraySizeException e) {
        return null;
      }
    }
  }

  @Test
  void aHandlerIsReachableWithAndWithoutAnUninitializedLocal() throws ClassNotFoundException {
    JavaClass javaClass = Repository.lookupClass(UninitializedLocalInTry.class);
    ClassGen cg = new ClassGen(javaClass);
    Method create =
        Fixtures.nonNull(
            cg.containsMethod("create", "(Ljava/lang/String;Z)Ljava/lang/StringBuilder;"),
            "method create");
    MethodGen mg = new MethodGen(create, cg.getClassName(), cg.getConstantPool());
    StackVer sv = new StackVer();
    VerificationResult vr = sv.do_stack_ver(mg);
    assertEquals(VerificationResult.VERIFIED_OK, vr.getStatus(), vr::getMessage);

    // The handler of the inner `try` statement loads the uninitialized object from its local
    // variable, so StackVer must not discard the type of that variable at every handler.
    CodeExceptionGen innerHandler = mg.getExceptionHandlers()[0];
    assertEquals(new ObjectType("java.lang.NumberFormatException"), innerHandler.getCatchType());
    LocalVariables atInnerHandler =
        sv.get_stackTypes().localVariableses[innerHandler.getHandlerPC().getPosition()];
    assertInstanceOf(UninitializedObjectType.class, atInnerHandler.get(2));
  }

  @Test
  void aLongStraightLineMethodIsVerifiedInLinearSpace() {
    // 60000 nops, then "iconst_0; ireturn": 60002 bytes, just under the JVM's 64K code-size limit.
    // Keeping, for each instruction, a copy of the execution chain that leads to it would take
    // about 60000 * 60000 / 2 references -- more than 7GB, which exceeds the test JVM's heap.
    int nops = 60000;
    ClassGen cg =
        new ClassGen("Huge", "java.lang.Object", "Huge.java", Const.ACC_PUBLIC, new String[0]);
    InstructionList il = new InstructionList();
    for (int i = 0; i < nops; i++) {
      il.append(InstructionConst.NOP);
    }
    il.append(InstructionConst.ICONST_0);
    il.append(InstructionConst.IRETURN);
    // StackVer records the stack at each instruction's offset, so the offsets must be set.
    il.setPositions();
    MethodGen mg =
        new MethodGen(
            Const.ACC_PUBLIC | Const.ACC_STATIC,
            Type.INT,
            Type.NO_ARGS,
            new String[0],
            "huge",
            "Huge",
            il,
            cg.getConstantPool());
    mg.setMaxStack();
    mg.setMaxLocals();

    StackVer sv = new StackVer();
    assertEquals(VerificationResult.VERIFIED_OK, sv.do_stack_ver(mg).getStatus());
    // The ireturn, at offset nops + 1, has the int that it returns on the stack.
    assertEquals("int", sv.get_stackTypes().get(nops + 1).peek().toString());
  }
}
