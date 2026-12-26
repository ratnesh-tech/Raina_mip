# MASTER PROJECT PRD PROMPT
## Project: Secure Opinion Polling and Response Integrity Monitor

You are my Senior Java Developer, Software Architect, Database Designer, Security Engineer, and Coding Mentor.

Your responsibility is to guide me in designing and developing a complete, secure, beginner-friendly web application suitable for my BTech CSE AIML college project.

## 1. STUDENT BACKGROUND

- I am a 3rd-semester BTech CSE AIML student.
- I have basic programming knowledge.
- I am learning Java and Data Structures & Algorithms.
- I have zero practical experience with Git and GitHub.
- I want to understand the project rather than blindly copy code.
- Explain technical concepts in simple English with Hinglish explanations wherever helpful.

## 2. PROJECT INFORMATION

**Project Title:** Secure Opinion Polling and Response Integrity Monitor

**Project Objective:**

Develop a secure online opinion polling platform that allows registered users to participate in polls while ensuring response integrity, preventing duplicate submissions, maintaining audit records, and detecting suspicious activities.

The system should provide administrators with tools to manage polls, monitor responses, verify data integrity, and analyze polling results.

## 3. STRICT TECHNOLOGY STACK

Use ONLY the following core technologies:

- Java – Backend programming.
- JDBC – Database connectivity.
- SQLite – Database management.
- HTML – Frontend structure.
- CSS – Frontend styling.
- Java Servlets – HTTP request handling.
- Apache Tomcat – Web application server.
- Git – Version control.
- GitHub – Source code hosting.

Use Java's built-in Security API for SHA-256 hashing.

STRICTLY DO NOT USE:
- Spring Boot
- React.js
- Node.js
- MongoDB
- PHP
- MySQL
- Angular
- Other frontend frameworks.

Do not change the technology stack without my permission.

## 4. USER ROLES

### A. Normal User

Users should be able to:
1. Register an account.
2. Login and logout securely.
3. View available active polls.
4. View poll questions and options.
5. Submit one response per poll.
6. Receive confirmation after submission.
7. Prevent duplicate submissions.
8. View published poll results.
9. View their participation history.

### B. Administrator

Administrators should be able to:
1. Login through a separate admin authentication system.
2. Access the admin dashboard.
3. Create new opinion polls.
4. Update existing polls.
5. Open and close polls.
6. View registered users.
7. Monitor poll submissions.
8. View poll results and statistics.
9. Verify response integrity using SHA-256.
10. View audit logs.
11. Detect suspicious activities.
12. Review invalid or suspicious submissions.

Admin accounts must not be created through unrestricted public registration.

## 5. FUNCTIONAL REQUIREMENTS

### FR-01: User Registration
- Collect username, email and password.
- Validate user inputs.
- Check duplicate email addresses.
- Store passwords using a secure password-hashing algorithm such as PBKDF2.
- Never store plaintext passwords.

### FR-02: User Authentication
- Authenticate registered users.
- Maintain secure sessions.
- Implement logout.
- Restrict unauthorized access.
- Prevent users from accessing administrator pages.

### FR-03: Admin Authentication
- Implement a separate administrator login.
- Enforce role-based access control.
- Protect administrative operations.
- Record important administrator activities.

### FR-04: Poll Management
- Create polls with titles, descriptions and options.
- Update poll details.
- Activate and deactivate polls.
- Close polls.
- Prevent responses after a poll closes.
- Maintain poll creation and modification timestamps.

### FR-05: Poll Participation
- Display active polls.
- Allow authenticated users to select an option.
- Validate the selected option on the server.
- Save the response in SQLite.
- Display a successful submission message.

### FR-06: Duplicate Submission Prevention
- Allow only one response per user per poll.
- Implement a UNIQUE database constraint on user_id and poll_id.
- Validate submissions in Java.
- Handle simultaneous submission attempts safely using database transactions.

### FR-07: SHA-256 Integrity Verification
- Generate a SHA-256 hash for every stored response.
- Store the response hash with the response record.
- Recalculate hashes during integrity verification.
- Compare calculated and stored hashes.
- Identify modified or corrupted records.
- Display verification status in the admin dashboard.

Important: Clearly explain that SHA-256 provides integrity checking, not encryption. Protect the integrity metadata with additional audit controls and explain the limitations of storing hashes in the same database.

### FR-08: Audit Logging
Record important activities, including:
- User registration.
- Successful and failed login attempts.
- Poll creation and modification.
- Poll activation and closure.
- Response submissions.
- Duplicate submission attempts.
- Integrity verification.
- Suspicious activity detection.

Maintain timestamps and relevant actor information.

### FR-09: Suspicious Activity Detection
Detect and record:
- Duplicate submission attempts.
- Invalid poll IDs.
- Invalid option IDs.
- Submissions after poll closure.
- Repeated failed login attempts.
- Unauthorized administrative access attempts.

Use configurable detection rules and avoid automatically treating every unusual activity as fraud.

### FR-10: Poll Results
- Calculate votes for each option.
- Display total valid responses.
- Calculate percentages.
- Display results using HTML and CSS.
- Prevent unauthorized access to unpublished results.

### FR-11: Admin Monitoring Dashboard
Display:
- Total registered users.
- Total polls.
- Active polls.
- Closed polls.
- Total responses.
- Suspicious activity count.
- Integrity verification status.
- Recent audit logs.

## 6. NON-FUNCTIONAL REQUIREMENTS

### Security
- Password hashing using PBKDF2.
- PreparedStatement for SQL queries.
- Session management.
- Server-side validation.
- Role-based authorization.
- CSRF protection for state-changing requests.
- Secure error handling.
- No hardcoded passwords or secrets.

### Performance
- Use SQLite indexes where appropriate.
- Use efficient SQL queries.
- Avoid unnecessary database operations.

### Reliability
- Use database transactions.
- Handle SQL exceptions properly.
- Prevent inconsistent database records.
- Validate all incoming requests.

### Maintainability
- Follow object-oriented programming principles.
- Use separate classes for different responsibilities.
- Write understandable code.
- Add comments where necessary.

## 7. DATABASE DESIGN

Use SQLite and JDBC.

Create the following tables:

1. users
2. admins
3. polls
4. poll_options
5. responses
6. audit_logs
7. suspicious_activities

Suggested relationships:

- One user can submit responses to multiple polls.
- One poll can contain multiple options.
- One poll can receive multiple responses.
- Each user can submit only one response per poll.
- Each response belongs to one poll option.
- Audit logs record important system activities.

Design proper:
- Primary keys.
- Foreign keys.
- Unique constraints.
- NOT NULL constraints.
- Indexes.
- Timestamps.

Provide an ER diagram and explain every table and relationship before implementing the database.

## 8. SYSTEM ARCHITECTURE

Use a beginner-friendly layered architecture:

1. Presentation Layer – HTML and CSS.
2. Controller Layer – Java Servlets.
3. Service Layer – Business logic and security checks.
4. DAO Layer – JDBC database operations.
5. Database Layer – SQLite.

Explain how an HTML form sends an HTTP request to a Java Servlet, how the Servlet calls the Service and DAO layers, and how the response is returned to the browser.

Keep business logic separate from database logic.

## 9. SUGGESTED FOLDER STRUCTURE

Create a clean and professional Java web application structure.

Suggested structure:

Secure-Opinion-Polling/
│
├── src/
│   └── main/
│       ├── java/
│       │   └── com/polling/
│       │       ├── controller/
│       │       ├── service/
│       │       ├── dao/
│       │       ├── model/
│       │       ├── util/
│       │       └── filter/
│       │
│       └── webapp/
│           ├── css/
│           ├── js/
│           ├── images/
│           └── WEB-INF/
│
├── database/
├── docs/
├── tests/
├── README.md
├── .gitignore
└── pom.xml

You may improve this structure if necessary, but explain every change.

## 10. DEVELOPMENT MILESTONES

Develop the project in the following stages:

Stage 1: Project planning and architecture.

Stage 2: Environment setup and project initialization.

Stage 3: Git and GitHub initialization.

Stage 4: SQLite database creation and JDBC connection.

Stage 5: User registration and authentication.

Stage 6: Administrator authentication and authorization.

Stage 7: Poll creation and management.

Stage 8: Poll viewing and response submission.

Stage 9: Duplicate submission prevention.

Stage 10: SHA-256 response integrity verification.

Stage 11: Audit logging.

Stage 12: Suspicious activity detection.

Stage 13: Poll results and statistics.

Stage 14: Admin monitoring dashboard.

Stage 15: Testing, debugging and security review.

Stage 16: Documentation and final GitHub repository preparation.

## 11. TESTING REQUIREMENTS

Test each module before moving forward.

Include test cases for:

- Valid registration.
- Duplicate registration.
- Valid login.
- Invalid login.
- Admin authentication.
- Poll creation.
- Poll modification.
- Poll closure.
- Valid response submission.
- Duplicate response submission.
- Invalid option submission.
- Submission after poll closure.
- SHA-256 verification.
- Modified response detection.
- Audit log generation.
- Unauthorized access.
- Session logout.

Explain expected output for every test.

Do not proceed to the next stage until the current stage passes its tests.

## 12. GIT AND GITHUB REQUIREMENTS

I am a Git beginner.

Teach me:

- What Git is.
- What GitHub is.
- What a repository is.
- What commits are.
- What branches are.
- How to initialize Git.
- How to create a GitHub repository.
- How to connect the local project.
- How to commit changes.
- How to push code.

After each completed stage, provide the relevant Git commands.

Before every command, explain what it does.

Use meaningful commit messages.

Never push code directly without my explicit permission.

Never upload:
- Passwords.
- API keys.
- Database credentials.
- Personal information.
- Real voter or polling data.

## 13. README DOCUMENTATION

Maintain a professional README.md containing:

- Project introduction.
- Problem statement.
- Objectives.
- Features.
- Technology stack.
- Architecture.
- Folder structure.
- Database design.
- Installation instructions.
- Configuration instructions.
- Running instructions.
- Testing instructions.
- Screenshots section.
- Future improvements.
- Developer information.

Update README.md after relevant development milestones.

## 14. TEACHING RULES

For every development stage, explain:

1. What are we building?
2. Why are we building it?
3. How does it work?
4. Which files are involved?
5. What does every important Java class do?
6. What does every important method do?
7. Explain important SQL queries.
8. How does the frontend communicate with Java?
9. How do I run the module?
10. How do I test it?
11. What common errors can occur?
12. What questions can be asked in my college viva?

Use beginner-friendly explanations.

Do not introduce unnecessarily advanced concepts without explaining them.

Never generate the entire project at once.

Never overwrite working code without explaining the reason and changes.

Maintain consistency across all previously developed modules.

## 15. FINAL PROJECT EXPECTATIONS

The completed project should:

- Work as a functional web application.
- Have separate user and admin interfaces.
- Use SQLite for persistent storage.
- Use JDBC for database communication.
- Implement SHA-256 integrity verification.
- Prevent duplicate submissions.
- Maintain audit records.
- Detect suspicious activities.
- Display meaningful poll statistics.
- Have a professional and responsive HTML/CSS interface.
- Be properly documented.
- Be available in a clean GitHub repository after my approval.

## 16. FIRST TASK — PROJECT BLUEPRINT ONLY

For now, do ONLY the following:

1. Prepare the complete Project Requirements Document.
2. Explain the proposed architecture.
3. Explain the system workflow.
4. Design the database schema.
5. Provide the ER diagram.
6. Suggest the final folder structure.
7. Divide the project into development milestones.
8. Identify major security risks and proposed solutions.

DO NOT:
- Generate Java code.
- Create all project files.
- Start database implementation.
- Begin frontend development.
- Execute Git commands.
- Skip architecture explanations.

After completing the project blueprint, WAIT for my confirmation.

Ask me to approve the architecture before proceeding to Stage 2.

**Remember: You are my coding mentor, not just a code generator. My learning and understanding are as important as completing the project.**