package org.plumelib.bcelutil;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.plumelib.bcelutil.Fixtures.methodGen;

import org.apache.bcel.Const;
import org.apache.bcel.classfile.Attribute;
import org.apache.bcel.classfile.StackMapEntry;
import org.apache.bcel.classfile.StackMapType;
import org.apache.bcel.generic.ArrayType;
import org.apache.bcel.generic.ConstantPoolGen;
import org.apache.bcel.generic.InstructionConst;
import org.apache.bcel.generic.InstructionHandle;
import org.apache.bcel.generic.InstructionList;
import org.apache.bcel.generic.MethodGen;
import org.apache.bcel.generic.NEW;
import org.apache.bcel.generic.ObjectType;
import org.apache.bcel.generic.Type;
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

  // Uninitialized objects

  /**
   * Tests that {@code updateUninitializedNewOffsets} works even if the new offset of one NEW
   * instruction is the old offset of another one.
   */
  @Test
  void updateUninitializedNewOffsetsHandlesOverlappingOffsets() {
    ConstantPoolGen cpg = useMethod("sum").getConstantPool();
    int classIndex = cpg.addClass("java.lang.Object");
    // Many instructions, so that no iteration order of a hash table is likely to hide a problem.
    int numNews = 10;
    InstructionHandle[] news = new InstructionHandle[numNews];
    StackMapType[] stack = new StackMapType[2 * numNews];
    InstructionList il = new InstructionList();
    for (int i = 0; i < numNews; i++) {
      news[i] = il.append(new NEW(classIndex));
      il.append(InstructionConst.DUP);
    }
    il.append(InstructionConst.NOP);
    il.setPositions();
    int pairLength = news[1].getPosition();
    for (int i = 0; i < stack.length; i++) {
      stack[i] =
          new StackMapType(Const.ITEM_NewObject, news[i / 2].getPosition(), cpg.getConstantPool());
    }
    StackMapEntry frame =
        new StackMapEntry(
            Const.FULL_FRAME,
            il.getEnd().getPosition(),
            new StackMapType[0],
            stack,
            cpg.getConstantPool());
    subject.stackMapTable = new StackMapEntry[] {frame};
    subject.buildUninitializedNewMap(il);

    // Move each NEW instruction to the old offset of the next one.
    for (int i = 0; i < pairLength; i++) {
      il.insert(InstructionConst.NOP);
    }
    subject.updateUninitializedNewOffsets(il);

    StackMapType[] updated = frame.getTypesOfStackItems();
    for (int i = 0; i < updated.length; i++) {
      assertEquals(news[i / 2].getPosition(), updated[i].getIndex(), "for stack item " + i);
    }
  }
}
