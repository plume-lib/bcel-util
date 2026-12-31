package org.plumelib.bcelutil;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.plumelib.bcelutil.Fixtures.methodGen;

import java.io.IOException;
import java.util.Arrays;
import org.apache.bcel.Const;
import org.apache.bcel.Repository;
import org.apache.bcel.classfile.Attribute;
import org.apache.bcel.classfile.JavaClass;
import org.apache.bcel.classfile.LocalVariable;
import org.apache.bcel.classfile.Method;
import org.apache.bcel.classfile.StackMapType;
import org.apache.bcel.generic.ASTORE;
import org.apache.bcel.generic.ArrayType;
import org.apache.bcel.generic.ClassGen;
import org.apache.bcel.generic.ConstantPoolGen;
import org.apache.bcel.generic.InstructionConst;
import org.apache.bcel.generic.InstructionFactory;
import org.apache.bcel.generic.InstructionList;
import org.apache.bcel.generic.MethodGen;
import org.apache.bcel.generic.ObjectType;
import org.apache.bcel.generic.Type;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Tests for the type-conversion and attribute helpers in {@link StackMapUtils}. StackMapUtils is
 * abstract and its members are protected, so the tests reach them through {@link Subject}.
 */
final class StackMapUtilsTest {

  /** Creates a StackMapUtilsTest. */
  StackMapUtilsTest() {}

  /** Gives the tests an instance of the abstract class under test. */
  private static final class Subject extends StackMapUtils {
    /** Creates a Subject. */
    Subject() {}
  }

  /** The object under test. */
  private final Subject subject = new Subject();

  /**
   * Points {@link #subject} at the constant pool of the fixture class's method with the given name,
   * and returns that method.
   *
   * @param name the name of the method to return
   * @return a MethodGen for the fixture class's method named {@code name}
   */
  private MethodGen useMethod(String name) {
    MethodGen mg = methodGen(name);
    subject.pool = mg.getConstantPool();
    return mg;
  }

  // addString

  @Test
  void addStringAppendsToTheEnd() {
    assertArrayEquals(new String[] {"a"}, subject.addString(new String[0], "a"));
    assertArrayEquals(
        new String[] {"a", "b", "c"}, subject.addString(new String[] {"a", "b"}, "c"));
  }

  @Test
  void addStringDoesNotModifyItsArgument() {
    String[] original = {"a", "b"};
    subject.addString(original, "c");
    assertArrayEquals(new String[] {"a", "b"}, original);
  }

  // typeToClassGetName

  @Test
  void typeToClassGetNameConvertsPrimitives() {
    assertEquals("int", StackMapUtils.typeToClassGetName(Type.INT));
    assertEquals("boolean", StackMapUtils.typeToClassGetName(Type.BOOLEAN));
    assertEquals("double", StackMapUtils.typeToClassGetName(Type.DOUBLE));
    assertEquals("void", StackMapUtils.typeToClassGetName(Type.VOID));
  }

  @Test
  void typeToClassGetNameConvertsObjectTypes() {
    assertEquals("java.lang.String", StackMapUtils.typeToClassGetName(Type.STRING));
    assertEquals(
        "java.util.Map$Entry",
        StackMapUtils.typeToClassGetName(new ObjectType("java.util.Map$Entry")));
  }

  @Test
  void typeToClassGetNameConvertsArrayTypesToDottedDescriptors() {
    assertEquals("[I", StackMapUtils.typeToClassGetName(new ArrayType(Type.INT, 1)));
    assertEquals("[[I", StackMapUtils.typeToClassGetName(new ArrayType(Type.INT, 2)));
    // The signature's slashes become dots.
    assertEquals(
        "[Ljava.lang.String;", StackMapUtils.typeToClassGetName(new ArrayType(Type.STRING, 1)));
  }

  // Type <-> StackMapType

  @Test
  void integralTypesBecomeItemInteger() {
    for (Type t : new Type[] {Type.BOOLEAN, Type.CHAR, Type.BYTE, Type.SHORT, Type.INT}) {
      StackMapType smt = subject.generateStackMapTypeFromType(t);
      assertEquals(Const.ITEM_Integer, smt.getType(), "for " + t);
      // All of these are int in the JVM's verification type system.
      assertEquals(Type.INT, subject.generateTypeFromStackMapType(smt), "for " + t);
    }
  }

  @Test
  void floatingPointAndLongTypesRoundTrip() {
    for (Type t : new Type[] {Type.FLOAT, Type.DOUBLE, Type.LONG}) {
      StackMapType smt = subject.generateStackMapTypeFromType(t);
      assertEquals(t, subject.generateTypeFromStackMapType(smt), "for " + t);
    }
  }

  @Test
  void objectTypesRoundTrip() {
    StackMapType smt = subject.generateStackMapTypeFromType(Type.STRING);
    assertEquals(Const.ITEM_Object, smt.getType());
    assertEquals(Type.STRING, subject.generateTypeFromStackMapType(smt));
  }

  @Test
  void arrayTypesRoundTrip() {
    ArrayType intArray = new ArrayType(Type.INT, 2);
    StackMapType smt = subject.generateStackMapTypeFromType(intArray);
    assertEquals(Const.ITEM_Object, smt.getType());
    assertEquals(intArray, subject.generateTypeFromStackMapType(smt));

    ArrayType stringArray = new ArrayType(Type.STRING, 1);
    assertEquals(
        stringArray,
        subject.generateTypeFromStackMapType(subject.generateStackMapTypeFromType(stringArray)));
  }

  @Test
  void voidHasNoStackMapType() {
    assertThrows(RuntimeException.class, () -> subject.generateStackMapTypeFromType(Type.VOID));
  }

  @Test
  void itemBogusBecomesNull() {
    // "ITEM_Bogus" is 'top' (undefined) in the JVM's verification nomenclature.
    StackMapType bogus = new StackMapType(Const.ITEM_Bogus, -1, subject.pool.getConstantPool());
    assertNull(subject.generateTypeFromStackMapType(bogus));
  }

  // fixLocalVariableTable

  /**
   * A class for which javac stores uninitialized objects in local variables. It does so if an
   * argument to a constructor is a {@code switch} expression that contains a {@code try} statement.
   */
  public static class UninitializedLocals {
    /** The value of this object. */
    public final int value;

    /**
     * Creates an UninitializedLocals.
     *
     * @param value an integer to store in the new object
     */
    public UninitializedLocals(int value) {
      this.value = value;
    }

    /**
     * Creates an UninitializedLocals. The compiled code stores {@code this} in a local variable
     * before calling {@code this(int)}.
     *
     * @param s a string that might represent an integer
     * @param useFallback true if the constructor uses the value 1 rather than parsing {@code s}
     */
    public UninitializedLocals(String s, boolean useFallback) {
      this(
          switch (useFallback ? 1 : 0) {
            case 0 -> {
              try {
                yield Integer.parseInt(s);
              } catch (NumberFormatException e) {
                yield -1;
              }
            }
            default -> 1;
          });
    }

    /**
     * Returns a new StringBuilder. The compiled code stores the uninitialized StringBuilder in a
     * local variable.
     *
     * @param s a string that might represent an integer
     * @param useFallback true if this method uses the capacity 1 rather than parsing {@code s}
     * @return a new StringBuilder
     */
    public static StringBuilder create(String s, boolean useFallback) {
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
    }

    /**
     * Returns a new StringBuilder, or null if its capacity would be negative. The compiled code
     * stores the uninitialized StringBuilder in a local variable. The handler of the outer {@code
     * try} statement is reachable both from code before that store and from code after it.
     *
     * @param s a string that might represent an integer
     * @param useFallback true if this method uses the capacity 1 rather than parsing {@code s}
     * @return a new StringBuilder, or null
     */
    public static @Nullable StringBuilder createWithinTry(String s, boolean useFallback) {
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

  /**
   * Calls {@code fixLocalVariableTable} on {@code mg}, then asserts that the local variable table
   * of the resulting method has an entry that the call created and whose type is {@code type}.
   *
   * @param mg a method that lacks a local variable table entry for some local variable
   * @param type the expected type of the new entry
   * @throws IOException if the stack map table cannot be created
   */
  private void checkNewLocal(MethodGen mg, Type type) throws IOException {
    subject.pool = mg.getConstantPool();
    subject.setCurrentStackMapTable(mg, Const.MAJOR_1_8);
    subject.fixLocalVariableTable(mg);
    subject.createNewStackMapAttribute(mg);
    mg.setMaxStack();
    LocalVariable[] locals =
        Fixtures.nonNull(mg.getMethod().getLocalVariableTable(), "local variable table")
            .getLocalVariableTable();
    assertTrue(
        Arrays.stream(locals)
            .anyMatch(lv ->
                lv.getName().startsWith("DaIkOnTeMp")
                    && lv.getSignature().equals(type.getSignature())),
        () -> "no new local of type " + type + " in " + Arrays.toString(locals));
  }

  /**
   * Returns the method of {@link UninitializedLocals} that has the given name and whose first
   * parameter is a String.
   *
   * @param name a method name, such as "create"
   * @return the method named {@code name} whose first parameter is a String
   * @throws ClassNotFoundException if BCEL cannot read the class
   */
  static MethodGen uninitializedLocalsMethod(String name) throws ClassNotFoundException {
    JavaClass javaClass = Repository.lookupClass(UninitializedLocals.class);
    ClassGen cg = new ClassGen(javaClass);
    for (Method m : javaClass.getMethods()) {
      if (m.getName().equals(name) && m.getSignature().startsWith("(Ljava/lang/String;")) {
        return new MethodGen(m, cg.getClassName(), cg.getConstantPool());
      }
    }
    throw new AssertionError("no method named " + name);
  }

  @Test
  void stackMapEntryHasLocalWithUninitializedObject() throws Exception {
    checkNewLocal(uninitializedLocalsMethod("create"), new ObjectType("java.lang.StringBuilder"));
  }

  @Test
  void stackMapEntryHasLocalWithUninitializedObjectWithinTry() throws Exception {
    checkNewLocal(
        uninitializedLocalsMethod("createWithinTry"), new ObjectType("java.lang.StringBuilder"));
  }

  @Test
  void stackMapEntryHasLocalWithUninitializedThis() throws Exception {
    checkNewLocal(uninitializedLocalsMethod("<init>"), Type.getType(UninitializedLocals.class));
  }

  @Test
  void localWithUninitializedObjectIsInNoStackMapEntry() throws IOException {
    ConstantPoolGen cpg = new ConstantPoolGen();
    InstructionFactory ifact = new InstructionFactory(cpg);
    InstructionList il = new InstructionList();
    il.append(ifact.createNew(Type.OBJECT));
    il.append(InstructionConst.DUP);
    il.append(new ASTORE(0));
    il.append(
        ifact.createInvoke(
            "java.lang.Object", "<init>", Type.VOID, Type.NO_ARGS, Const.INVOKESPECIAL));
    il.append(InstructionConst.ALOAD_0);
    il.append(InstructionConst.ARETURN);
    MethodGen mg =
        new MethodGen(
            Const.ACC_PUBLIC | Const.ACC_STATIC,
            Type.OBJECT,
            Type.NO_ARGS,
            new String[0],
            "create",
            "Generated",
            il,
            cpg);
    mg.setMaxStack();
    checkNewLocal(mg, Type.OBJECT);
  }

  // getSize

  @Test
  void longAndDoubleOccupyTwoSlots() {
    assertEquals(2, subject.getSize(subject.generateStackMapTypeFromType(Type.LONG)));
    assertEquals(2, subject.getSize(subject.generateStackMapTypeFromType(Type.DOUBLE)));
  }

  @Test
  void otherTypesOccupyOneSlot() {
    assertEquals(1, subject.getSize(subject.generateStackMapTypeFromType(Type.INT)));
    assertEquals(1, subject.getSize(subject.generateStackMapTypeFromType(Type.FLOAT)));
    assertEquals(1, subject.getSize(subject.generateStackMapTypeFromType(Type.STRING)));
    assertEquals(
        1, subject.getSize(subject.generateStackMapTypeFromType(new ArrayType(Type.INT, 1))));
  }

  // Attribute helpers

  @Test
  void stackMapTableIsFoundOnAMethodWithBranches() {
    // "sum" contains a loop, so javac emits a StackMapTable for it.
    Attribute found =
        Fixtures.nonNull(
            subject.getStackMapTableAttribute(useMethod("sum")), "sum's StackMapTable attribute");
    assertEquals("StackMapTable", subject.getAttributeName(found));
  }

  @Test
  void stackMapTableIsAbsentFromAStraightLineMethod() {
    // "getValue" has no branches, so it needs no StackMapTable.
    assertNull(subject.getStackMapTableAttribute(useMethod("getValue")));
  }

  @Test
  void attributeNameDeterminesTheAttributePredicates() {
    MethodGen mg = useMethod("sum");
    int examined = 0;
    for (Attribute a : mg.getCodeAttributes()) {
      String name = subject.getAttributeName(a);
      assertFalse(name.isEmpty(), "an attribute name should not be empty");
      assertEquals(name.equals("LocalVariableTypeTable"), subject.isLocalVariableTypeTable(a));
      assertEquals(name.equals("StackMapTable"), subject.isStackMapTable(a));
      examined++;
    }
    assertEquals(mg.getCodeAttributes().length, examined);
  }

  @Test
  void removeLocalVariableTypeTableLeavesOtherAttributes() {
    MethodGen mg = useMethod("sum");
    subject.removeLocalVariableTypeTable(mg);
    for (Attribute a : mg.getCodeAttributes()) {
      assertFalse(subject.isLocalVariableTypeTable(a));
    }
  }
}
