# Shadow Vault screencast

**Egembergenov Dastan, SE**

Submission v1.0.0, Capstone build 1.6.0, Windows x64, 1920 × 1080, 6 minutes 46 seconds

[Watch the English screencast on Google Drive](https://drive.google.com/file/d/1zJJMmhB2APzLqL9qiEh7nimhDcFE4mkL/view?usp=drivesdk) · [Get the demonstrated Windows installer](https://github.com/M1lvin/shadow-vault/releases/tag/v1.0.0)

The author recorded the English voice-over. The MP4 includes optional English captions. The app windows use a temporary profile with fictional data. The installation segment shows a real quiet install via PowerShell. The walkthrough uses timed JavaFX window captures and a preselected test backup path. The viewer queries that backup in read-only mode.

## English rehearsal script

The chapter times match the video. The author shortened some lines while recording. The captions in the MP4 follow the edited speech.

### 00:00  Shadow Vault

Hello, my name is Egembergenov Dastan, from group S E. This is Shadow Vault, my Java programming capstone.

### 00:10  Windows installation

Shadow Vault stores logins and private notes locally. Here, a PowerShell test runs the Windows installer in quiet mode. It checks the file, verifies both shortcuts, and opens the application using its bundled Java runtime. After a reinstall, the test can still read the original login and note.

### 00:36  Create a vault

I’ll use fictional data for this demonstration. On the first launch, I choose a username and enter my master password twice. The application requires at least eight characters.

### 00:52  An incorrect password

I’ll deliberately enter a wrong password. The message keeps the reason general. Five consecutive failures block further attempts for thirty seconds.

### 01:05  Unlock the vault

Now I enter the correct password. I can choose a theme for this device. I’ll keep Black Glass.

### 01:16  First steps

The guided tour shows where to add a login, open notes, and search. I can skip the tour or open it again from the sidebar.

### 01:30  Create a category

I’m organizing accounts for a field trip. I’ll add a category called Fieldwork. I can change its color, pin it, or move it in the sidebar.

### 01:44  Save a login

My first entry is the trip mailbox. I add the website and the login details. The form checks the web address before saving. Once I save the record, I can see it under Fieldwork. The password stays hidden.

### 02:04  Edit and copy

I’ll shorten the title and mark the mailbox as a favorite. When I copy the login, a timer starts. The app tries to clear its copy only if the clipboard still contains it.

### 02:21  Add another account

Next I’ll add an archive for the trip. I’m deliberately using the same weak test password for both entries so we can see how the security report handles it.

### 02:35  Store a secure note

I’ll also save a secure note called Field notes. The meeting point is the north gate on Monday. Remember that sentence, because I’ll delete this note and recover it later.

### 02:51  Find an item

The Notes view shows just the note. In All items, I can find the archive by its website address. Clearing the search brings back all three entries.

### 03:05  Dashboard and quick actions

The dashboard shows my favorite mailbox and recent changes. Control K opens the command palette. I’ll search for Customize dashboard. Here I can move blocks, hide them or add new ones. Cancel keeps my original layout.

### 03:23  Settings and privacy

Settings lets me adjust the appearance and the workspace. Under Privacy, I can change the idle lock time, how long passwords stay visible, and the clipboard timer.

### 03:37  Generate a password

The generator lets me choose the length and character groups. I’ve generated a twenty-character example and hidden the result. I can use it in a new login draft.

### 03:51  Review weak and reused passwords

Security center checks saved logins locally. Both example accounts appear under Reused. I would give each website its own password, then update each saved login. Editing the vault alone cannot change a password on a website.

### 04:08  Map account dependencies

Here is the problem that inspired Shadow Map. What happens if I lose my email account? I select Field mail as the provider and add a recovery link to Field archive. The direction matters. The archive depends on the mailbox for recovery.

### 04:29  Simulate losing access

Focus centers the selected account. Simulate loss highlights the archive because it depends on Field mail. With more connections, I can trace indirect effects too. The simulation uses only the links I entered, and changes nothing on the websites.

### 04:47  Back up the vault

I’m back in Secure notes. I can still see our meeting point. I’ll create a backup called Fieldwork dot D B. The confirmation tells me the app saved the copy.

### 05:03  Delete the note

I’ll delete Field notes and confirm the title. The notes list is now empty. Let’s see if the backup can bring it back.

### 05:15  Restore the backup

I select the backup and check the file details. Replace vault saves a safety copy of the current database before applying the backup. When restoration finishes, the application returns to the sign-in screen.

### 05:32  Verify the recovered text

I sign in with the credentials from that backup and open Notes again. Field notes is back. The original sentence still says to meet at the north gate on Monday.

### 05:48  Inspect the SQLite backup

This read-only SQLite viewer opens the same backup. I can read the two titles. Look at the login, password and note columns. Each contains encoded encrypted data. Even the two identical test passwords have different stored values because each encryption uses a fresh random value.

### 06:09  How the application saves an item

Here is the Java code behind that table. The data access object uses a prepared statement. It binds the title and website directly. For the private fields, it calls AES encryption in G C M mode before binding each value. The master password itself has a separate salted verifier.

### 06:31  Lock the vault

Finally, I lock the vault. The session clears its key. A backup can replace a lost database, but I still need the master password to open it. Thank you.
