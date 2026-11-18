# Registration profile setup

The native Profile step now implements the approved photo mockup using the existing campus glass, Poppins and blue actions. The photo remains optional after email verification and above the required student details. The picker opens a circular confirmation preview; Cancel keeps the previous photo, Use this photo updates it, and Remove restores the default avatar without rebuilding or clearing the form. An unreadable image cannot be confirmed. Upload failure exposes Retry photo upload and Continue without photo directly in the footer. Continuing without a photo clears the pending image and still requires server-confirmed registration completion.

The college selector has exactly these three options. Names are displayed and stored in full:

| College | Program choices |
| --- | --- |
| College of Computing and Information Sciences | Bachelor of Science in Computer Science; Bachelor of Science in Information Technology |
| College of Technology and Allied Sciences | Bachelor of Science in Electrical Technology; Bachelor of Science in Food Technology; Bachelor of Science in Electronics Technology |
| College of Criminal Justice | Bachelor of Science in Criminology |

The Program selector is disabled until a college is chosen. Changing colleges clears the previous program, including when the new college has only one program. Saved valid college/program selections survive form recreation. Both Android validation and the server reject mismatched combinations.

The catalog lives in the existing private registration configuration as `programsByCollege`, with the flat `colleges` and `programs` arrays retained for compatibility. Migration `20261115231526_registration_college_programs.sql` updates the configuration and existing service-only validator. It does not rewrite student records. Previously completed accounts can keep their stored academic labels while editing other profile fields; a changed academic pair must satisfy the new catalog. Identity, required-field, verified-email, Student ID, completion, and permission checks remain enforced.

The college expansions and Electronics Technology wording were checked against [BISU program offerings](https://bisu.edu.ph/program-offerings/) and the [campus Electronics Technology page](https://bisubalilihan.com/academics/colleges/ctas/bs-electronics-technology/). Food Technology follows the user's requested program name.

Validation results and deployment status are recorded after the final checks. Device UI tests require a connected Android device. The selected photo is currently held in the registration ViewModel: it survives screen recreation but returns to the optional default after process death. Existing account-scoped student detail drafts still resume. Real picker/Storage end-to-end testing remains separate from local validation.
