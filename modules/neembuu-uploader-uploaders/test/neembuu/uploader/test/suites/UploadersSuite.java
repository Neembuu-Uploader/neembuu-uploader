/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package neembuu.uploader.test.suites;

import neembuu.uploader.uploaders.ClicknUploadTest;
import neembuu.uploader.uploaders.DepositFilesTest;
import neembuu.uploader.uploaders.FileJokerTest;
import neembuu.uploader.uploaders.MediaFireTest;
import neembuu.uploader.uploaders.NitroFlareTest;
import neembuu.uploader.uploaders.NovaFileTest;
import neembuu.uploader.uploaders.OneFichierTest;
import neembuu.uploader.uploaders.SendSpaceTest;
import neembuu.uploader.uploaders.SugarSyncTest;
import neembuu.uploader.uploaders.UpStoreTest;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.runner.RunWith;
import org.junit.runners.Suite;

/**
 * Test suite for uploaders.
 * @author davidepastore
 */
@RunWith(Suite.class)
@Suite.SuiteClasses({
    ClicknUploadTest.class,
    DepositFilesTest.class,
    FileJokerTest.class,
    MediaFireTest.class,
    NitroFlareTest.class,
    NovaFileTest.class,
    OneFichierTest.class,
    SendSpaceTest.class,
    SugarSyncTest.class,
    UpStoreTest.class
})
public class UploadersSuite {

    @BeforeClass
    public static void setUpClass() throws Exception {
    }

    @AfterClass
    public static void tearDownClass() throws Exception {
    }

    @Before
    public void setUp() throws Exception {
    }

    @After
    public void tearDown() throws Exception {
    }
    
}
