package com.shuochen.local;

import org.junit.Test;

import static org.junit.Assert.*;

public class MiniPythonTest {

    @Test public void printsAndCalculates() {
        MiniPython.Result r = MiniPython.run("x = 2 + 3 * 4\nprint('x=', x)\nprint(10 / 4)");
        assertTrue(r.error, r.ok);
        assertEquals("x= 14\n2.5\n", r.output);
    }

    @Test public void rangeLoopAndIf() {
        String code = "s = 0\nfor i in range(1, 5):\n    s = s + i\nif s > 5:\n    print('sum', s)\nelse:\n    print('small')";
        MiniPython.Result r = MiniPython.run(code);
        assertTrue(r.error, r.ok);
        assertEquals("sum 10\n", r.output);
    }

    @Test public void fStringAndList() {
        MiniPython.Result r = MiniPython.run("name = 'ET'\nprint(f'hello {name}')\nprint(len([1,2,3]))");
        assertTrue(r.error, r.ok);
        assertEquals("hello ET\n3\n", r.output);
    }

    @Test public void rejectsImport() {
        MiniPython.Result r = MiniPython.run("import os\nprint(os.getcwd())");
        assertFalse(r.ok);
        assertTrue(r.error.contains("import"));
    }
}
