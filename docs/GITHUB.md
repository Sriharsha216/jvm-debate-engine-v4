# Put V4.1 in its own GitHub repository

The files in this directory are ready for a first commit. They include Java source, the runnable JAR, the standalone notebook, the frozen research inputs and the paper draft. Model weights and credentials are excluded. Keep the original V3 repository for provenance.

## Windows with no project in VS Code

1. Extract the release ZIP. In VS Code choose **File → Open Folder** and pick **jvm-debate-engine-v4**, the directory containing pom.xml. Open **Terminal → New Terminal**.
2. With Git and GitHub CLI installed, use the commands below. Complete the GitHub sign-in in your own browser. If Git asks for a name and email, use your own author identity and optionally your GitHub no-reply email.
3. Review the staged summary. The final command creates a new private repository and sends the commit to GitHub. Run it only when ready to publish to your account.

```powershell
git init -b main
git add .
git diff --cached --stat
git commit -m "Release JVM Debate Engine 4.1 with bounded claim verification"
gh auth login
gh repo create jvm-debate-engine-v4 --private --source=. --remote=origin --push
```

If this repository name already exists, choose an unused repository name. Avoid force-pushing. You can also use the VS Code Source Control panel to initialize, stage, commit and publish privately. Upload the extracted files with the directory structure intact. A lone ZIP at repository root will not expose the source or activate the workflow.

## Verify the upload

The top level should display README.md, pom.xml, src, dist, studies, docs and colab. Check **Actions → Verify JVM Debate V4**. Confirm author information and review the included traces before making the repository public. For a release, tag the verified commit v4.1.0 and attach the original ZIP.

[GitHub guide to publishing local code](https://docs.github.com/en/repositories/creating-and-managing-repositories/adding-locally-hosted-code-to-github)
