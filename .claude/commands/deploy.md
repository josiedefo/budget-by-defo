Deploy the budget-by-defo application to AWS App Runner by running the deploy script and waiting for its final result.

The script builds and pushes the image, waits up to 20 minutes for the rollout, then checks that the live app requires
sign-in. That is longer than a foreground command may run, so it must run in the background.

Steps:
1. Run this once with the PowerShell tool and `run_in_background: true` (the working directory is already the project
   root). Do not set a timeout, and do not use `Start-Process` or `&`:
   `powershell.exe -ExecutionPolicy Bypass -File ".\deploy.ps1"`
2. Tell the user it has started, that it can take 20 minutes or more, that the Claude app must stay open until it
   finishes, and that the deployment is not confirmed until you report back. Then end your turn. You are notified when
   the script exits, so do not poll. If the user asks for progress, read the output so far.
3. When it exits, read the end of its output and report the result:
   - **Success** only if the exit code is 0 **and** the output contains "Deployment complete". Include the App Runner
     console link from the output.
   - **Anything else is a failure**, including a script that was stopped or cut off. Give the exact error. If the output
     says the new version is not confirmed, or it stopped after the push began without "Deployment complete", say
     plainly that the previous version may still be running and, if that is the version without sign-in, that the app is
     still open to anyone.
4. Do not run the script again after a failure unless the user asks. A rollout may still be in progress.

If the user passes an argument (e.g. `/deploy us-west-2`), add it as the `-Region` parameter: `-Region $ARGUMENTS` at the
end of the command.

Do not ask for confirmation — just run it.
