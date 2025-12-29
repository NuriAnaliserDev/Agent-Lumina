package com.example.terminal

import android.content.Context
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.errors.GitAPIException
import org.eclipse.jgit.lib.PersonIdent
import org.eclipse.jgit.revwalk.RevCommit
import java.io.File
import java.util.Date
import java.util.TimeZone

class GitHandler(private val context: Context) {

    private val prefs = context.getSharedPreferences("git_prefs", Context.MODE_PRIVATE)

    fun executeGitCommand(currentDir: File, args: List<String>): String {
        if (args.isEmpty()) return "usage: git <command> [<args>]"

        val command = args[0]
        return try {
            when (command) {
                "config" -> gitConfig(currentDir, args.drop(1))
                "clone" -> gitClone(currentDir, args.drop(1))
                "init" -> gitInit(currentDir)
                "status" -> gitStatus(currentDir)
                "add" -> gitAdd(currentDir, args.drop(1))
                "commit" -> gitCommit(currentDir, args.drop(1))
                "log" -> gitLog(currentDir)
                else -> "git: '$command' is not a git command. See 'git --help'."
            }
        } catch (e: Exception) {
            "Error: ${e.message}\n"
        }
    }

    private fun gitConfig(dir: File, args: List<String>): String {
        // git config [user.name|user.email] "Value"
        if (args.isEmpty()) return "usage: git config <key> <value>"
        
        if (args.size >= 2) {
            val key = args[0]
            val value = args.drop(1).joinToString(" ").replace("\"", "")
            
            // 1. Try Local Config (if in repo)
            if (File(dir, ".git").exists()) {
                val git = Git.open(dir)
                val config = git.repository.config
                val section = key.substringBefore(".")
                val name = key.substringAfter(".")
                config.setString(section, null, name, value)
                config.save()
                git.close()
                return ""
            } else {
                // 2. Global Config (SharedPreferences)
                // Only support user.name and user.email for now
                if (key == "user.name" || key == "user.email") {
                    prefs.edit().putString(key, value).apply()
                    return "(Global) Set $key = $value"
                } else {
                    return "fatal: not in a git directory. Only user.name and user.email can be set globally."
                }
            }
        }
        return "usage: git config <key> <value>"
    }

    private fun gitClone(currentDir: File, args: List<String>): String {
        if (args.isEmpty()) return "usage: git clone <url> [directory]"
        
        val url = args[0]
        val directoryName = if (args.size > 1) args[1] else url.substringAfterLast("/").substringBefore(".git")
        val cloneDir = File(currentDir, directoryName)
        
        if (cloneDir.exists()) return "fatal: destination path '$directoryName' already exists and is not an empty directory."

        return try {
            Git.cloneRepository()
                .setURI(url)
                .setDirectory(cloneDir)
                .call()
            "Cloning into '$directoryName'...\nDone."
        } catch (e: Exception) {
            "Clone failed: ${e.message}"
        }
    }

    private fun gitInit(dir: File): String {
        Git.init().setDirectory(dir).call()
        return "Initialized empty Git repository in ${dir.absolutePath}/.git/"
    }

    private fun gitStatus(dir: File): String {
        if (!File(dir, ".git").exists()) return "fatal: not a git repository"
        
        val git = Git.open(dir)
        val status = git.status().call()
        val sb = StringBuilder()
        
        // Check branch safely
        val branch = git.repository.branch ?: "unknown"
        sb.append("On branch $branch\n")

        if (status.isClean) {
            sb.append("nothing to commit, working tree clean")
        } else {
            if (status.added.isNotEmpty()) sb.append("Changes to be committed:\n\tnew: ${status.added}\n")
            if (status.changed.isNotEmpty()) sb.append("Changes not staged:\n\tmod: ${status.changed}\n")
            if (status.untracked.isNotEmpty()) sb.append("Untracked files:\n\t${status.untracked}\n")
        }
        
        git.close()
        return sb.toString()
    }

    private fun gitAdd(dir: File, args: List<String>): String {
        if (!File(dir, ".git").exists()) return "fatal: not a git repository"
        if (args.isEmpty()) return "Nothing specified."

        val git = Git.open(dir)
        val addCommand = git.add()
        
        if (args.contains(".")) {
             addCommand.addFilepattern(".")
        } else {
            args.forEach { addCommand.addFilepattern(it) }
        }
        
        addCommand.call()
        git.close()
        return "" 
    }

    private fun gitCommit(dir: File, args: List<String>): String {
        if (!File(dir, ".git").exists()) return "fatal: not a git repository"
        
        var message = ""
        val mIndex = args.indexOf("-m")
        if (mIndex != -1 && mIndex + 1 < args.size) {
             message = args[mIndex + 1]
        } else if (args.contains("-am")) {
             message = args[args.indexOf("-am") + 1]
        }

        if (message.isEmpty()) return "Aborting commit due to empty commit message."

        val git = Git.open(dir)
        
        // READ CONFIG (Local Priority, then Global)
        val config = git.repository.config
        var userName = config.getString("user", null, "name")
        var userEmail = config.getString("user", null, "email")
        
        if (userName.isNullOrEmpty()) {
            userName = prefs.getString("user.name", "CyberUser")
        }
        if (userEmail.isNullOrEmpty()) {
            userEmail = prefs.getString("user.email", "user@terminal.local")
        }
        
        val author = PersonIdent(userName, userEmail) 
        git.commit().setMessage(message).setAuthor(author).setCommitter(author).call()
        git.close()
        
        return "[main] $message"
    }

    private fun gitLog(dir: File): String {
        if (!File(dir, ".git").exists()) return "fatal: not a git repository"
        
        val git = Git.open(dir)
        val logs = git.log().call()
        val sb = StringBuilder()
        
        for (rev in logs) {
            sb.append("commit ${rev.name}\n")
            sb.append("Author: ${rev.authorIdent.name} <${rev.authorIdent.emailAddress}>\n")
            sb.append("Date:   ${rev.authorIdent.`when`}\n\n")
            sb.append("    ${rev.fullMessage}\n\n")
        }
        git.close()
        return sb.toString()
    }
}
